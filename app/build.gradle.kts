import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Read local signing settings from the ignored keystore.properties file.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasSigning = keystoreProps.getProperty("storeFile")?.let {
    rootProject.file(it).exists()
} ?: false

android {
    namespace = "com.sonara.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.sonara.app"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 29
        targetSdk = 34
        versionCode = 39
        versionName = "1.6.4"
        manifestPlaceholders["appLabel"] = "Sonara"
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = if (providers.gradleProperty("sonaraQa").isPresent) ".qa110" else ".dev"
            manifestPlaceholders["appLabel"] = if (providers.gradleProperty("sonaraQa").isPresent) "Sonara QA" else "Sonara Dev"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The database library is large. Phones use only these two architectures.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            // A shrunk build under the QA id can be tested next to the real app.
            if (providers.gradleProperty("sonaraQa").isPresent) {
                applicationIdSuffix = ".qa110"
                manifestPlaceholders["appLabel"] = "Sonara QA"
                // Device tests call app and library code by name, so this variant keeps it.
                if (providers.gradleProperty("sonaraShrunkTests").isPresent) {
                    proguardFiles("proguard-tests.pro")
                    testProguardFile("proguard-tests-apk.pro")
                }
            }
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
        }
    }
    // Run device tests on the shrunk build: -PsonaraQa -PsonaraShrunkTests
    if (providers.gradleProperty("sonaraShrunkTests").isPresent) testBuildType = "release"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // The in-app switch must work offline for both languages.
    bundle { language { enableSplit = false } }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation("com.google.re2j:re2j:1.8")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("net.zetetic:sqlcipher-android:4.6.1")
    implementation("androidx.sqlite:sqlite-ktx:2.4.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.8.3")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.09.02"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("junit:junit:4.13.2")
}

// Inspect the packaged manifest, including permissions contributed by libraries.
val verifyOfflineRelease by tasks.registering {
    dependsOn("packageRelease")
    val apkDir = layout.buildDirectory.dir("outputs/apk/release")
    val aapt = androidComponents.sdkComponents.sdkDirectory.map { it.file("build-tools/${android.buildToolsVersion}/aapt") }
    doLast {
        val apks = apkDir.get().asFile.listFiles().orEmpty().filter { it.extension == "apk" }
        check(apks.isNotEmpty()) { "Release APK missing" }
        apks.forEach { apk ->
            val permissions = providers.exec {
                commandLine(aapt.get().asFile, "dump", "permissions", apk)
            }.standardOutput.asText.get()
            check("android.permission.INTERNET" !in permissions) { "Internet permission in ${apk.name}" }
        }
    }
}
tasks.matching { it.name == "assembleRelease" }.configureEach { dependsOn(verifyOfflineRelease) }
