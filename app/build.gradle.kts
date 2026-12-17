plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val robolectricSdk by configurations.creating

val robolectricSdkDirectory = layout.buildDirectory.dir("robolectric-sdk")
val robolectricSdkJarName = "android-all-instrumented-9-robolectric-4913185-2-i7.jar"

val prepareRobolectricSdk by tasks.registering(Sync::class) {
    from(robolectricSdk) {
        // Make the exact Maven-style filename Robolectric's LocalDependencyResolver requests.
        rename { robolectricSdkJarName }
    }
    into(robolectricSdkDirectory)

    doLast {
        val sdkJar = robolectricSdkDirectory.get().file(robolectricSdkJarName).asFile
        if (!sdkJar.isFile || sdkJar.length() == 0L) {
            val contents = robolectricSdkDirectory.get().asFile.listFiles()
                ?.joinToString { it.name } ?: "<directory missing>"
            throw GradleException(
                "Robolectric SDK jar missing or empty: ${sdkJar.absolutePath}; directory contents: ${contents}"
            )
        }
        logger.lifecycle("Prepared Robolectric SDK: ${sdkJar.name} (${sdkJar.length()} bytes)")
    }
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showExceptions = true
        showCauses = true
        showStackTraces = true
    }
    dependsOn(prepareRobolectricSdk)
    systemProperty("robolectric.dependency.dir", robolectricSdkDirectory.get().asFile.absolutePath)
    systemProperty("robolectric.offline", "true")
}

android {
    namespace = "com.example.aigamebuddy"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.aigamebuddy"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("APP_VERSION_CODE")?.toIntOrNull() ?: 1)
        versionName = providers.gradleProperty("VERSION_NAME").orElse("0.1.0").get()
    }

    val releaseStoreFile = System.getenv("ANDROID_KEYSTORE_FILE")
    val releaseStorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
    val releaseKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
    val releaseKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")
    val hasReleaseSigning = !releaseStoreFile.isNullOrBlank() &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("stableRelease") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            // Use the standard Android debug signing for debug builds.
        }
        getByName("release") {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("stableRelease")
            }
            isMinifyEnabled = false
        }
    }

    // Debug/unit-test tasks must configure without release credentials; release assembly must not.
    gradle.taskGraph.whenReady {
        val requestsRelease = allTasks.any { it.name.contains("Release", ignoreCase = true) }
        if (requestsRelease && !hasReleaseSigning) {
            throw GradleException("Permanent Android release signing is required. Configure the GitHub Actions signing secrets.")
        }
    }

    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Bundled Latin OCR model: available offline immediately after APK installation.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    // Pin API 28's pre-instrumented framework jar; resolve it before tests run.
    robolectricSdk("org.robolectric:android-all-instrumented:9-robolectric-4913185-2-i7")
}
