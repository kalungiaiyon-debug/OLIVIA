plugins {
    id("com.android.application")
}

android {
    namespace = "com.olivia.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.olivia.assistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "1.5"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
