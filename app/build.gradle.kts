import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Kept outside the repository. Updates install over the old app only when signed with the same key.
val signing = Properties().apply {
    val file = rootProject.file(System.getenv("VOXIFY_SIGNING") ?: "signing.properties")
    if (file.exists()) file.inputStream().use(::load)
}

android {
    namespace = "ro.voxify.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "ro.voxify.app"
        minSdk = 26
        targetSdk = 36
        // Android installs an update only when this number is higher; GitHub counts its builds.
        val build = System.getenv("VOXIFY_BUILD")?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "1.0.$build"
        // The file for Google Play leads to the store for new versions, never to an APK of its own.
        buildConfigField("boolean", "PLAY", "${System.getenv("VOXIFY_PLAY") == "true"}")
        // Real phones and tablets; the others are only for emulators and would make the file much larger.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    signingConfigs {
        if (signing.containsKey("storeFile")) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the key the file stays unsigned: one signed with the debug key could never be updated.
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions.unitTests.isIncludeAndroidResources = true
    testOptions.unitTests.all {
        it.maxHeapSize = "3g"
        it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
        // Lets the screen test draw as a phone does.
        it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
    }
    packaging.resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.compose)
    implementation(libs.navigation.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.work.runtime)
    implementation(libs.datastore)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.guava)
    implementation(libs.pdfbox.android)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.mlkit.text)
    implementation(libs.mlkit.scanner)
    implementation(libs.mlkit.ink)
    implementation(libs.mlkit.translate)
    implementation(libs.browser)
    implementation(libs.onnxruntime)

    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.media3.test.utils.robolectric)
}
