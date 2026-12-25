// Key layouts and touch geometry. Plain Kotlin with no android.* imports, so its
// tests run on the JVM in seconds; packaged as an Android library only so the
// app module can depend on it without another Gradle plugin.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.ngosen.keyboard"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    lint {
        warningsAsErrors = true
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "OldTargetApi", "NewerVersionAvailable")
    }
}

dependencies {
    testImplementation(libs.junit)
}
