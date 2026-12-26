plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.detekt)
}

android {
    namespace = "com.pridefulapps.ads"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }
    buildTypes {
        debug {
            enableUnitTestCoverage = true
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
    // Public API uses these types.
    api(libs.activity)
    api(libs.fragment)

    implementation(libs.ads.mobile.sdk)
    implementation(libs.user.messaging.platform)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.config)
    implementation(libs.lifecycle.process)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.coroutines.android)
    implementation(libs.core.ktx)
    implementation(libs.appcompat)
    implementation(libs.material)

    constraints {
        // Google's SDKs bring 32.0.1, which has a known security problem.
        implementation(libs.guava) { because("CVE-2026-102554 is fixed in 33.7.2") }
    }

    testImplementation(libs.junit)
}
