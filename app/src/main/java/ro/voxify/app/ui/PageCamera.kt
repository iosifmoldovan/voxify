package ro.voxify.app.ui

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import ro.voxify.app.app
import ro.voxify.app.tr

/**
 * Photographs pages of paper with the scanner of Google Play services, which finds the edges of a page, straightens it and takes
 * the next one. It runs outside the app, so the app needs no leave to use the camera.
 */
@Composable
fun photographPages(): () -> Unit {
    val app = LocalContext.current.app
    val activity = LocalActivity.current
    val message = LocalMessage.current
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pdf?.uri?.let(app.library::importPhotos)
    }
    return {
        val options = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setPageLimit(100)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF).setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        fun failed() = message(tr("Camera pentru pagini nu a putut porni. Are nevoie de Serviciile Google Play și, prima dată, de internet.", "The page camera couldn't start. It needs Google Play services and, the first time, the internet."))
        if (activity == null) failed()
        else runCatching { GmsDocumentScanning.getClient(options).getStartScanIntent(activity).addOnSuccessListener { camera.launch(IntentSenderRequest.Builder(it).build()) }.addOnFailureListener { failed() } }.onFailure { failed() }
    }
}
