// Android Studio / Gradle compatible configuration (zero third-party dependencies).
// For fast offline CLI compilation, run ../scripts/build-apk.sh
plugins {
    id("com.android.application") version "8.5.2"
}

android {
    namespace = "org.bharatos.sandbox"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.bharatos.sandbox"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("AndroidManifest.xml")
            java.srcDirs("src")
            res.srcDirs("res")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isDebuggable = false
        }
    }
}
