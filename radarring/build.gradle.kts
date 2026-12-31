plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "com.shieldrj.radarring"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.shieldrj.radarring"
        minSdk = 34 // Weather readings need Watch Face Format version 2, which is Wear OS 5.
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlinOptions {
        jvmTarget = "21"
    }


    // The checks every face shares, and this one's own.
    sourceSets["test"].java.srcDirs("../shared-test/every-face", "src/test/java")
}

dependencies {
    // Unit tests only. A watch face bundle must ship no code, so never add "implementation".
    testImplementation(kotlin("stdlib"))
    testImplementation("junit:junit:4.13.2")
}
