plugins {
    id("com.android.library")
}

android {
    namespace = "io.github.rajibcse94.securekeyboard"
    compileSdk = 36
    resourcePrefix = "securekeyboard_"

    defaultConfig {
        minSdk = 24
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    testImplementation(project(":bank-server-example"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
