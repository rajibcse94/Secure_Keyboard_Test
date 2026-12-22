plugins {
    id("com.android.application")
}

android {
    namespace = "com.example.securekeypad"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.securekeypad"
        minSdk = 30
        targetSdk = 36
        versionCode = 2
        versionName = "1.1-demo"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
