plugins { alias(libs.plugins.android.application) }
android { namespace = "ro.tihna.app"; compileSdk { version = release(37) { minorApiLevel = 2 } } }
