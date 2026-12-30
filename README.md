# Agile Prices for Android and Wear OS

How much does electricity cost right now? If you can wait, when’s the cheapest
time to run the washing machine?

Choose your Octopus Agile region and tell the app how long the cycle takes.
You’ll see the current price in p/kWh and the cheapest time to start. If your
machine has a whole-hour delay timer, use **Start in** or **Finish in** to see
which setting costs least.

On your phone, explore half-hourly prices on the graph, add a home screen widget
or turn on alerts for zero and negative prices. On Wear OS, use the Tile for
the cheapest window or put the current price on your watch face.

## Choose your region

The app uses public Agile import rates. You don’t need an API key. Set up the
phone and watch separately and check the region against your Octopus account.

The location suggestion uses GB electricity-region boundaries obtained from
[Northern Powergrid Open Data](https://northernpowergrid.opendatasoft.com/api/explore/v2.1/catalog/datasets/all_dno_boundaries/exports/geojson), under the [Northern Powergrid Open Data Licence v1.0](https://northernpowergrid.opendatasoft.com/p/opendatalicence/). Supported by Northern Powergrid Open Data. The suggestion is only a convenience: the electricity account remains authoritative, especially near boundaries.

## Build from source

Install JDK 25 and set `JAVA_HOME` to it, or select it as the Gradle JDK in
Android Studio. The phone and Wear builds target Java 17 bytecode.

```sh
env GRADLE_USER_HOME="$PWD/.gradle-local" ./gradlew testPhoneDebugUnitTest testWearDebugUnitTest assemblePhoneDebug assembleWearDebug
```

See the [developer guide](docs/development.md) for the price calculation,
project layout, tests and checks on phones and watches.

The app is independent and is not affiliated with, endorsed by or sponsored by Octopus Energy.
