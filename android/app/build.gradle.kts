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
        versionCode = 5
        versionName = "1.4"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
