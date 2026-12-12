// Top-level build file. Plugins are declared here and applied in the modules.
plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 9 compiles Kotlin itself ("built-in Kotlin"); declaring the Kotlin
    // plugin here only pins the Kotlin version, it is not applied to :app.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
