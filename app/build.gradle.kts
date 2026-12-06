plugins {
    id("com.android.application")
    id("com.chaquo.python")
}

android {
    namespace = "dev.caleb.hudlgrab"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.caleb.hudlgrab"
        minSdk = 24
        targetSdk = 36
        // Release builds pass -PappVersionName=1.2.3 (from the git tag). versionCode is
        // derived from it (1.2.3 -> 10203) so it always increases with the version,
        // unless -PappVersionCode overrides it.
        val appVersionName = (project.findProperty("appVersionName") as String?) ?: "1.0.0"
        versionName = appVersionName
        versionCode = (project.findProperty("appVersionCode") as String?)?.toInt()
            ?: appVersionName.substringBefore('-').split('.')
                .map { it.toIntOrNull() ?: 0 }
                .let { (it + listOf(0, 0, 0)).take(3) }
                .let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }

        val updateRepo = (project.findProperty("updateRepo") as String?)
            ?: "ZeroIndex-x636A06/hudl-dl"
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

chaquopy {
    defaultConfig {
        version = "3.14"
        pip {
            options("--no-deps")
            install("yt-dlp")
            install("certifi")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
}
