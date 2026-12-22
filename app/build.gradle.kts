plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val robolectricSdkApi28 by configurations.creating
val robolectricSdkApi33 by configurations.creating
val robolectricSdkApi35 by configurations.creating

val robolectricSdkDirectory = layout.buildDirectory.dir("robolectric-sdk")
val robolectricSdkJarNames = listOf(
    "android-all-instrumented-9-robolectric-4913185-2-i7.jar",
    "android-all-instrumented-13-robolectric-9030017-i7.jar",
    "android-all-instrumented-15-robolectric-12650502-i7.jar"
)

val prepareRobolectricSdk by tasks.registering(Sync::class) {
    // Preserve Maven artifact filenames so LocalDependencyResolver can find each exact SDK.
    from(robolectricSdkApi28)
    from(robolectricSdkApi33)
    from(robolectricSdkApi35)
    into(robolectricSdkDirectory)

    doLast {
        val directory = robolectricSdkDirectory.get().asFile
        val missing = robolectricSdkJarNames.filter { name ->
            val jar = directory.resolve(name)
            !jar.isFile || jar.length() == 0L
        }
        if (missing.isNotEmpty()) {
            val contents = directory.listFiles()?.joinToString { it.name } ?: "<directory missing>"
            throw GradleException(
                "Robolectric SDK jars missing or empty: ${missing.joinToString()}; directory contents: ${contents}"
            )
        }
        robolectricSdkJarNames.forEach { name ->
            val jar = directory.resolve(name)
            logger.lifecycle("Prepared Robolectric SDK: ${jar.name} (${jar.length()} bytes)")
        }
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
    implementation("androidx.work:work-runtime-ktx:2.10.0")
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
    // Keep both exact SDK artifacts available to LocalDependencyResolver.
    robolectricSdkApi28("org.robolectric:android-all-instrumented:9-robolectric-4913185-2-i7")
    robolectricSdkApi33("org.robolectric:android-all-instrumented:13-robolectric-9030017-i7")
    robolectricSdkApi35("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}
