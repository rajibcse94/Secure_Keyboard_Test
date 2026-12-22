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
        versionCode = 7
        versionName = "1.6-demo"
    }
    buildTypes {
        release {
            // Unlike a debug build, nobody with a cable can attach a debugger to this one and read its memory.
            // It uses the test signing key. A real app needs its own private key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":securekeyboard"))
    // Only because the pretend bank runs inside this demo. A real app must never contain the server part.
    implementation(project(":bank-server-example"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
