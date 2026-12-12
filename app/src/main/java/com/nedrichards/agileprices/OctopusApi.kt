package com.nedrichards.agileprices

import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

interface OctopusClient {
    suspend fun discoverLatestAgileProduct(): ProductDetailDto

    suspend fun standardUnitRates(
        productCode: String,
        tariffCode: String,
        periodFrom: Instant,
        periodTo: Instant,
    ): List<PriceWindow>
}

class OctopusApi(
    client: OkHttpClient = sharedClient,
    private val json: Json = Json { ignoreUnknownKeys = true },
    baseUrl: String = "https://api.octopus.energy/v1/",
) : OctopusClient {
    private val client = client.newBuilder().followRedirects(false).build()
    private val productsUrl = "${baseUrl}products/".toHttpUrl()

    override suspend fun discoverLatestAgileProduct(): ProductDetailDto {
        val latest = selectLatestActiveAgileProduct(fetchAllProducts(), Instant.now())
            ?: throw OctopusApiException("No active Agile import tariff was found.")

        return get(productsUrl.newBuilder().addPathSegment(latest.code).addPathSegment("").build())
    }

    override suspend fun standardUnitRates(
        productCode: String,
        tariffCode: String,
        periodFrom: Instant,
        periodTo: Instant,
    ): List<PriceWindow> {
        val base = productsUrl.newBuilder()
            .addPathSegment(productCode)
            .addPathSegment("electricity-tariffs")
            .addPathSegment(tariffCode)
            .addPathSegments("standard-unit-rates/")
            .addQueryParameter("period_from", periodFrom.toString())
            .addQueryParameter("period_to", periodTo.toString())
            .build()

        val rates = mutableListOf<RateDto>()
        forEachPage(base) { url ->
            val page = get<RatePageDto>(url)
            rates += page.results
            page.next
        }

        return rates.mapNotNull { rate ->
            val validFrom = parseInstantOrNull(rate.validFrom)
            val validTo = parseInstantOrNull(rate.validTo)
            val value = rate.valueIncVat
            if (validFrom == null || validTo == null || validTo <= validFrom || value == null) {
                null
            } else {
                PriceWindow(validFrom, validTo, value)
            }
        }.sortedBy { it.validFrom }
    }

    private suspend fun fetchAllProducts(): List<ProductSummaryDto> {
        val products = mutableListOf<ProductSummaryDto>()
        forEachPage(productsUrl) { url ->
            val page = get<ProductListDto>(url)
            products += page.results
            page.next
        }
        return products
    }

    // Pagination may change the query only. Bound both cycles and unique page chains.
    private suspend fun forEachPage(first: HttpUrl, read: suspend (HttpUrl) -> String?) {
        val seen = mutableSetOf<HttpUrl>()
        var url = first
        while (seen.size < MAX_PAGES && seen.add(url)) {
            val next = read(url) ?: return
            url = next.toHttpUrlOrNull()
                ?.takeIf { it == first.newBuilder().encodedQuery(it.encodedQuery).build() }
                ?: throw IOException("Invalid Octopus pagination link.")
        }
        throw IOException("Too many Octopus API pages.")
    }

    private companion object {
        val sharedClient by lazy {
            OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(20)).build()
        }
        const val MAX_PAGES = 32
        const val MAX_PAGE_BYTES = 2L * 1024 * 1024
    }

    private suspend inline fun <reified T> get(url: HttpUrl): T =
        withContext(Dispatchers.IO) {
            val body = suspendCancellableCoroutine<String> { continuation ->
                val call = client.newCall(Request.Builder().url(url).build())
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        continuation.resumeWith(Result.failure(e))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        // Keep cancellation active through body reads and close even if the caller left.
                        continuation.resumeWith(runCatching { response.use { it.readPage() } })
                    }
                })
            }
            json.decodeFromString<T>(body)
        }

    private fun Response.readPage(): String {
        if (!isSuccessful) {
            throw OctopusApiException(
                message = "Octopus API returned HTTP $code.",
                statusCode = code,
            )
        }
        if (body.source().request(MAX_PAGE_BYTES + 1)) {
            throw IOException("Octopus API response too large.")
        }
        return body.string().also {
            if (it.isBlank()) throw IOException("Octopus API returned an empty response.")
        }
    }
}

fun selectLatestActiveAgileProduct(
    products: List<ProductSummaryDto>,
    now: Instant,
): ProductSummaryDto? =
    products
        .filter { product ->
            val code = product.code.uppercase()
            code.contains("AGILE") &&
                !code.contains("EXPORT") &&
                !code.contains("OUTGOING") &&
                (product.direction == null || product.direction.equals("IMPORT", ignoreCase = true)) &&
                (product.availableFrom == null || parseInstantOrNull(product.availableFrom)?.isAfter(now) == false) &&
                product.isBusiness != true &&
                (product.availableTo == null || (parseInstantOrNull(product.availableTo)?.isAfter(now) == true))
        }
        .sortedWith(
            compareByDescending<ProductSummaryDto> { parseInstantOrNull(it.availableFrom) }
                .thenByDescending { it.code },
        )
        .firstOrNull()

fun buildRegionToTariffsMap(
    productData: ProductDetailDto,
    regionCodeToName: Map<String, String>,
): Map<String, List<TariffOption>> {
    val regionToTariffs = regionCodeToName.keys.associateWith { mutableListOf<TariffOption>() }
    val productName = productData.fullName ?: "Agile Tariff"

    productData.singleRegisterElectricityTariffs.forEach { (regionCode, paymentMethods) ->
        val regionName = regionCodeToName[regionCode] ?: return@forEach
        val tariffCode = paymentMethods["direct_debit_monthly"]?.code
            ?: paymentMethods.values.firstNotNullOfOrNull { it.code }
            ?: return@forEach

        regionToTariffs[regionCode]?.add(TariffOption(tariffCode, "$productName ($regionName)"))
    }

    return regionToTariffs
}

class OctopusApiException(
    message: String,
    val statusCode: Int? = null,
) : Exception(message)

@Serializable
data class ProductListDto(
    val next: String? = null,
    val results: List<ProductSummaryDto> = emptyList(),
)

@Serializable
data class ProductSummaryDto(
    val code: String,
    @SerialName("available_from")
    val availableFrom: String? = null,
    @SerialName("available_to")
    val availableTo: String? = null,
    @SerialName("is_business")
    val isBusiness: Boolean? = null,
    val direction: String? = null,
)

@Serializable
data class ProductDetailDto(
    val code: String,
    @SerialName("full_name")
    val fullName: String? = null,
    @SerialName("single_register_electricity_tariffs")
    val singleRegisterElectricityTariffs: Map<String, Map<String, TariffCodeDto>> = emptyMap(),
)

@Serializable
data class TariffCodeDto(
    val code: String? = null,
)

@Serializable
data class RatePageDto(
    val next: String? = null,
    val results: List<RateDto> = emptyList(),
)

@Serializable
data class RateDto(
    @SerialName("valid_from")
    val validFrom: String? = null,
    @SerialName("valid_to")
    val validTo: String? = null,
    @SerialName("value_inc_vat")
    val valueIncVat: Double? = null,
)

private fun parseInstantOrNull(value: String?): Instant? =
    runCatching {
        value?.let(Instant::parse)
    }.getOrNull()
