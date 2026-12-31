// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
  dependencies {
    // Align AGP's Bouncy Castle modules and require a patched Guava on the build classpath.
    classpath(platform(libs.android.build.bouncycastle.bom))
    constraints {
      add("classpath", libs.android.build.guava)
    }
  }
}

plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.compose.compiler) apply false
  alias(libs.plugins.kotlin.serialization) apply false
}
