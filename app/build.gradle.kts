plugins {
    id("com.android.application")
}

android {
    namespace = "cloud.ispbill.bkashsync"
    compileSdk = 36

    defaultConfig {
        applicationId = "cloud.ispbill.bkashsync"
        minSdk = 24
        targetSdk = 36
        versionCode = 3
        versionName = "1.2"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Installed by hand on the bKash phone only (never the Play Store): the debug key is enough.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}
