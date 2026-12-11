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

// The 速成 data: compiled by :dictgen (Stage B) and packaged as assets with its notice.
val syncQuickAssets = tasks.register<Sync>("syncQuickAssets") {
    dependsOn(":dictgen:compileQuickData")
    from(rootProject.file("dictgen/build/generated/quickAssets/quick.bin"))
    from(rootProject.file("data/quick/NOTICE.md")) { rename { "QuickData-NOTICE.txt" } }
    into(layout.buildDirectory.dir("generated/quickAssets"))
}
android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/quickAssets"))
tasks.configureEach {
    val readsAssets = (name.startsWith("merge") && name.endsWith("Assets")) || name.startsWith("lint") ||
        (name.startsWith("generate") && name.contains("Lint"))
    if (readsAssets) dependsOn(syncQuickAssets)
    // QuickDataTest reads the compiled file.
    if (name.startsWith("test") && name.endsWith("UnitTest")) dependsOn(":dictgen:compileQuickData")
}

dependencies {
    implementation(project(":quickcore"))
    testImplementation("junit:junit:4.13.2")
}
