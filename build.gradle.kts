buildscript {
    dependencies {
        // AGP 9 ships built-in Kotlin with a runtime dependency on an older Kotlin Gradle plugin;
        // this raises it to the catalog version.
        // https://developer.android.com/build/releases/agp-9-0-0-release-notes#runtime-dependency-on-kgp
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.spotless)
}

// Spotless does not read .editorconfig for ktlint; these are the same settings, for formatting here.
val ktlintSettings =
    mapOf(
        "ktlint_code_style" to "android_studio",
        "max_line_length" to 120,
        "ij_kotlin_allow_trailing_comma" to true,
        "ij_kotlin_allow_trailing_comma_on_call_site" to true,
        "ktlint_function_naming_ignore_when_annotated_with" to "Composable",
    )

spotless {
    kotlin {
        target("app/src/**/*.kt")
        ktlint(libs.versions.ktlint.get()).editorConfigOverride(ktlintSettings)
    }
    kotlinGradle {
        target("*.gradle.kts", "app/*.gradle.kts")
        ktlint(libs.versions.ktlint.get()).editorConfigOverride(ktlintSettings)
    }
}
