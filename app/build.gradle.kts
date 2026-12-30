plugins {
    id("com.android.application")
}

// Set by the release workflow. Local builds without a key are left unsigned.
val signingKey = System.getenv("SIGNING_KEYSTORE")?.let { file(it) }

android {
    namespace = "io.parker.videoshrink"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.parker.videoshrink"
        minSdk = 29
        targetSdk = 36
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (signingKey != null) {
            create("release") {
                storeFile = signingKey
                storePassword = "videoshrink"
                keyAlias = "videoshrink"
                keyPassword = "videoshrink"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion")
    }
}

dependencies {
    val media3 = "1.11.2"
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    implementation("androidx.media3:media3-common:$media3")
    implementation("androidx.core:core:1.13.1")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
