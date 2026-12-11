plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.passport.wubi86"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.passport.wubi86"
        minSdk = 23
        targetSdk = 36
        versionCode = 18
        versionName = "2.0.1"

        testInstrumentationRunner = "android.test.InstrumentationTestRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }

    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(project(":quickcore"))
    testImplementation("junit:junit:4.13.2")
}
