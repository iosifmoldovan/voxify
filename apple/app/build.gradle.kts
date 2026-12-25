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

/** What the Android app says of a phone, said of the device at hand: "vocea telefonului" is "vocea iPad-ului". */
val device = "\${ro.voxify.app.apple.DEVICE}"
val wording = listOf(
    "Caută „Text în vorbire” în setările telefonului." to "Vocile se descarcă din Setări → Accesibilitate → Conținut citit → Voci.",
    "Look for “Text-to-speech” in your phone's settings." to "Voices are downloaded in Settings → Accessibility → Spoken Content → Voices.",
    // New versions come through TestFlight or the App Store.
    "OutlinedButton({ links.openUri(LATEST) }, Modifier.padding(top = 8.dp)) { Text(tr(\"Descarcă ultima versiune\", \"Download the latest version\")) }" to "",
    "de obicei la Google" to "la Apple", "usually to Google" to "to Apple",
    "Telefonul" to "$device-ul", "telefonului" to "$device-ului", "telefonul" to "$device-ul", "pe telefon" to "pe $device", "\"Phone voice\"" to "\"$device voice\"",
) + listOf("the", "The", "your", "Your", "this", "as").map { "$it phone" to "$it $device" }

/** The files that are used as they are. They are copied, because the maker of the database reads whole folders. */
val shared = tasks.register<Sync>("sharedSources") {
    from("../../app/src/main/java") { exclude(own) }
    filter { line -> if ('"' in line) wording.fold(line) { l, (from, to) -> l.replace(from, to) } else line }
    inputs.property("wording", wording.toString())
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
