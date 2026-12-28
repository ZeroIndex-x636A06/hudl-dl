import java.util.Properties

plugins {
    id("com.android.application")
    id("com.chaquo.python")
    id("org.jetbrains.kotlin.plugin.compose")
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
        val appVersionName = (project.findProperty("appVersionName") as String?) ?: "1.2.1"
        versionName = appVersionName
        versionCode = (project.findProperty("appVersionCode") as String?)?.toInt()
            ?: appVersionName.substringBefore('-').split('.')
                .map { it.toIntOrNull() ?: 0 }
                .let { (it + listOf(0, 0, 0)).take(3) }
                .let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }

        val updateRepo = (project.findProperty("updateRepo") as String?)
            ?: "ZeroIndex-x636A06/hudl-dl"
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")

        // Phones are arm64. x86_64 is only for emulators and would add 16 MB to every download, so
        // builds made for release (which must pass -PappVersionName) leave it out.
        ndk {
            abiFilters += "arm64-v8a"
            if (!project.hasProperty("appVersionName")) abiFilters += "x86_64"
        }
    }

    // The app is English only; drop the 80 other languages its libraries bring.
    androidResources {
        localeFilters += "en"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Release signing reads a properties file kept outside the repo (storeFile, storePassword, keyAlias,
    // keyPassword). Default: ~/.android/hudl-dl-release.properties; override with -PreleaseSigningProps=path.
    // Without the file, release builds come out unsigned.
    val signingProps = file(
        (project.findProperty("releaseSigningProps") as String?)
            ?: "${System.getProperty("user.home")}/.android/hudl-dl-release.properties",
    )
    val releaseSigning = if (signingProps.isFile) {
        val p = Properties()
        signingProps.inputStream().use { p.load(it) }
        signingConfigs.create("release") {
            storeFile = file(p.getProperty("storeFile"))
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("keyPassword")
        }
    } else {
        null
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            signingConfig = releaseSigning
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // The release build under its own app id, able to reach the local test server (tools/dl.sh).
        // It installs next to the real app, so testing never touches its data or sign-in.
        create("perf") {
            initWith(getByName("release"))
            applicationIdSuffix = ".perf"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    sourceSets.getByName("perf").res.srcDir("src/debug/res")

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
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

    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.navigation:navigation-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("androidx.test:core:1.6.1")
}

// A release built without -PappVersionName would carry the debug default above, and the
// in-app updater would then keep offering that release over itself. Refuse to build one.
gradle.taskGraph.whenReady {
    val release = listOf(":app:assembleRelease", ":app:bundleRelease").any { hasTask(it) }
    if (release && !project.hasProperty("appVersionName")) {
        throw GradleException("Release builds need -PappVersionName=X.Y.Z (from the git tag).")
    }
}
