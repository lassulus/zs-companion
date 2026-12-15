plugins {
    id("com.android.application")
}

android {
    namespace = "us.lassul.zscompanion"
    // Same build-tools as flake.nix provides.
    buildToolsVersion = "37.0.0"
    compileSdk {
        version = release(37) { minorApiLevel = 0 }
    }

    defaultConfig {
        applicationId = "us.lassul.zscompanion"
        minSdk = 29
        targetSdk = 37
        // The release workflow checks that the pushed tag is v<versionName>.
        versionCode = 8
        versionName = "0.1.7"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".probe"
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // android.util.Log in code under JVM unit tests returns defaults instead of throwing.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Plain-Java MQTT 3.1.1 client: one small jar, no dependencies.
    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")
    // ADB client for the box's own adbd (switching the client WiFi, see AaWifi).
    implementation("dev.mobile:dadb:2.0.0")
    testImplementation("junit:junit:4.13.2")
}
