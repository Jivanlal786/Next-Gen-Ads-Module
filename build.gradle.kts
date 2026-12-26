import org.sonarqube.gradle.SonarExtension

buildscript {
    // Only the CodeQL scan asks for another Kotlin version, so the lock files don't fit it.
    val codeQlKotlin = providers.gradleProperty("codeqlKotlin").orNull
    dependencies {
        // AGP has Kotlin built in; this picks the Kotlin version.
        val kotlinVersion = codeQlKotlin ?: libs.versions.kotlin.get()
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin") { version { strictly(kotlinVersion) } }
    }
    if (codeQlKotlin == null) configurations.classpath { resolutionStrategy.activateDependencyLocking() }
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

// The lock files hold the exact version of every library and build plugin, also of those that others bring along.
// After a version change run: ./gradlew :dependencies :ads:dependencies :sample:dependencies --write-locks
dependencyLocking {
    lockAllConfigurations()
}

subprojects {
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
