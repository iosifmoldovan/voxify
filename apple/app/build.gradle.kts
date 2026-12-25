// Voxify for iPad and iPhone. The screens, the library and the player are the files of the Android app; what they take from
// Android stands in src/iosMain/kotlin/android and androidx, and what Apple does in a way of its own in src/iosMain/kotlin/voxify.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.ksp)
}

/** Files of the Android app that Apple devices need a version of their own for. */
val own = listOf(
    "MainActivity", "VoxifyApp",
    "data/AudioProbe", "data/Export", "data/Handwriting", "data/KeyVault", "data/PageReader", "data/PdfExtractor", "data/Translator", "data/VoiceNotes", "data/VoxifyDb",
    "player/PlayButtonReceiver", "player/PlaybackService", "ui/InkPainter", "ui/WordSheet", "voice/PhoneVoice", "work/Downloads", "work/Reminder", "work/TextScan",
).map { "ro/voxify/app/$it.kt" }

/** The files that are used as they are. They are copied, because the maker of the database reads whole folders. */
val shared = tasks.register<Sync>("sharedSources") {
    from("../../app/src/main/java") { exclude(own) }
    into(layout.buildDirectory.dir("shared"))
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "VoxifyKit"
            isStatic = true
            linkerOpts("-lsqlite3")
        }
    }
    compilerOptions { freeCompilerArgs.addAll("-Xallow-kotlin-package", "-Xexpect-actual-classes") }
    sourceSets {
        all { languageSettings { optIn("kotlinx.cinterop.ExperimentalForeignApi"); optIn("kotlinx.cinterop.BetaInteropApi"); optIn("kotlin.experimental.ExperimentalObjCName") } }
        iosMain {
            kotlin.srcDir(shared)
            dependencies {
                implementation(project(":apple:core"))
                implementation(libs.cmp.runtime)
                implementation(libs.cmp.foundation)
                implementation(libs.cmp.ui)
                implementation(libs.cmp.material3)
                implementation(libs.cmp.icons)
                implementation(libs.cmp.navigation)
                implementation(libs.cmp.lifecycle)
                implementation(libs.room.runtime)
                implementation(libs.sqlite.bundled)
                implementation(libs.datastore.core)
                implementation(libs.coil.compose)
            }
        }
    }
}

dependencies {
    add("kspIosArm64", libs.room.compiler)
    add("kspIosSimulatorArm64", libs.room.compiler)
}
