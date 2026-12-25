// The core of Voxify for Apple devices. It compiles the very files of the Android core; what those take from Java stands in src/commonMain.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    iosArm64()
    iosSimulatorArm64()
    // Runs the tests of the core on the build server, without a Mac.
    linuxX64 {
        // Patterns run many times faster in a finished build, which is what people get.
        binaries.test(listOf(org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.RELEASE))
        testRuns["test"].setExecutionSourceFrom(binaries.getTest("RELEASE"))
    }
    compilerOptions { freeCompilerArgs.addAll("-Xallow-kotlin-package", "-Xexpect-actual-classes") }
    sourceSets {
        commonMain {
            kotlin.srcDir("../../core/src/main/kotlin")
            kotlin.exclude("ro/voxify/core/Xhtml.kt")
            dependencies {
                api(libs.coroutines.core)
                api(libs.serialization.json)
                api(libs.okio)
                api(libs.atomicfu)
                api(libs.ksoup)
                api(libs.datetime)
            }
        }
        commonTest {
            kotlin.srcDir("../../core/src/test/kotlin")
            // These read XML or their own resources with classes that only Java has.
            kotlin.exclude("**/InkTest.kt", "**/AudioChaptersTest.kt")
            dependencies { implementation(kotlin("test")) }
        }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach { testLogging { events("started", "passed", "failed", "standard_out"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } }
