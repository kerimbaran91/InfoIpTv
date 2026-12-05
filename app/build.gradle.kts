plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.kerim.infoiptv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kerim.infoiptv"
        minSdk = 24
        targetSdk = 34
        versionCode = runNumber
        versionName = "1.$runNumber"
    }

    signingConfigs {
        create("release") {
            storeFile = file("infoiptv.jks")
            storePassword = "infoiptv2026"
            keyAlias = "infoiptv"
            keyPassword = "infoiptv2026"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug { signingConfig = signingConfigs.getByName("release") }
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/**", "META-INF/LICENSE*", "META-INF/NOTICE*") }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil:2.7.0")
    implementation("com.google.zxing:core:3.5.3")
    // own ADB connection to the stick (replaces typing commands in Termux)
    implementation("dev.mobile:dadb:1.2.9") {
        // its published POM wrongly drags test libraries along
        exclude(group = "org.junit.platform"); exclude(group = "org.junit.jupiter"); exclude(group = "org.junit.vintage")
        exclude(group = "junit"); exclude(group = "org.opentest4j"); exclude(group = "org.apiguardian")
        exclude(group = "org.graalvm.buildtools"); exclude(group = "org.hamcrest")
    }
}
