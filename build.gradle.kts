plugins {
    id("com.android.application") version "8.5.2"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

kotlin { jvmToolchain(17) }

android {
    namespace = "com.nicitaacom.pdfreader"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nicitaacom.pdfreader"
        // Android 14 brings its own PDF engine (PdfRendererPreV), so no PDF library is needed
        minSdk = 34
        versionCode = 1
        versionName = "1.0"
        resourceConfigurations += "en"
    }

    buildTypes {
        // a 2nd icon next to the release build: it lists the folder pdf-reader-test only
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures { buildConfig = true }
    dependenciesInfo { includeInApk = false }
    packaging { resources.excludes += setOf("META-INF/**", "kotlin/**", "DebugProbesKt.bin") }
}

dependencies {
    // the 2 base classes every screen and every card starts from
    implementation("androidx.activity:activity:1.8.0") { exclude(group = "androidx.profileinstaller") }
    // FileProvider: hands 1 PDF to Telegram, Bluetooth and the others in the share list
    implementation("androidx.core:core:1.13.0")
}
