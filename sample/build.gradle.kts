plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.detekt)
}

// The sample runs without Firebase. Add your google-services.json to try Remote Config and events.
if (file("google-services.json").exists()) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
}

// The app holds every library of the project, so its lock file sits in the root, where scanners look for one.
dependencyLocking {
    lockFile = rootProject.file("gradle.lockfile")
}

android {
    namespace = "com.pridefulapps.ads.sample"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.pridefulapps.ads.sample"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures {
        viewBinding = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":ads"))
    implementation(libs.core.ktx)
    implementation(libs.core.splashscreen)
    implementation(libs.appcompat)
    implementation(libs.coroutines.android)
    implementation(libs.lifecycle.runtime)
    implementation(libs.material)
}
