plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "com.shieldrj.radar"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.shieldrj.radar"
        minSdk = 34
        targetSdk = 34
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

}

dependencies {
    // gradle.properties turns the automatic one off, for the faces' sake.
    implementation(kotlin("stdlib"))
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    // Android's own org.json is an empty shell in unit tests.
    testImplementation("org.json:json:20240303")
}
