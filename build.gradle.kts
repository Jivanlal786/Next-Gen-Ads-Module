import org.sonarqube.gradle.SonarExtension

buildscript {
    dependencies {
        // AGP has Kotlin built in; this picks the Kotlin version. Only the CodeQL scan asks for another one.
        val kotlinVersion = providers.gradleProperty("codeqlKotlin").getOrElse(libs.versions.kotlin.get())
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin") { version { strictly(kotlinVersion) } }
    }
}

plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.sonarqube)
}

// Only the pipeline uses this. The token comes from the SONAR_TOKEN secret and never from a file.
sonar {
    properties {
        property("sonar.organization", "jivanlal786")
        property("sonar.projectKey", "Jivanlal786_Next-Gen-Ads-Module")
        property("sonar.projectName", "Next-Gen Ads Module")
        // A failed quality gate fails the pipeline.
        property("sonar.qualitygate.wait", "true")
    }
}

subprojects {
    // The lock files hold the exact version of every library, also of those that others bring along. After a version
    // change run: ./gradlew :ads:dependencies :sample:dependencies --write-locks
    val isCodeQlBuild = providers.gradleProperty("codeqlKotlin").isPresent
    configurations.matching { it.name == "debugRuntimeClasspath" || it.name == "releaseRuntimeClasspath" }.configureEach {
        if (!isCodeQlBuild) resolutionStrategy.activateDependencyLocking()
    }
    configure<SonarExtension> {
        properties {
            property("sonar.kotlin.detekt.reportPaths", "build/reports/detekt/detekt.xml")
            property("sonar.androidLint.reportPaths", "build/reports/lint-results-debug.xml")
            property("sonar.coverage.jacoco.xmlReportPaths", "build/reports/coverage/test/debug/report.xml")
        }
    }
}
