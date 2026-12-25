@file:Suppress("unused")

package androidx.activity.result.contract

import android.content.Bookmarks
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import java.io.File
import kotlinx.cinterop.useContents
import platform.AVFAudio.AVAudioSession
import platform.Foundation.NSItemProvider
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.writeToFile
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.UniformTypeIdentifiers.loadDataRepresentationForContentType
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import ro.voxify.app.apple.Screen

abstract class ActivityResultContract<I, O> { abstract fun launch(input: I, onResult: (O) -> Unit) }

/** Held while its window is open; the window itself does not hold it. */
private var listening: NSObject? = null

private class Files(private val onEnd: (List<NSURL>) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) { listening = null; onEnd(didPickDocumentsAtURLs.filterIsInstance<NSURL>()) }
    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) { listening = null; onEnd(emptyList()) }
}

private fun choose(types: Array<String>, several: Boolean, onEnd: (List<NSURL>) -> Unit) {
    val known = types.filter { it != "application/octet-stream" }.mapNotNull { UTType.typeWithMIMEType(it) }
    val picker = UIDocumentPickerViewController(forOpeningContentTypes = if ("application/octet-stream" in types || "*/*" in types || known.isEmpty()) listOf(UTTypeItem) else known)
    picker.allowsMultipleSelection = several
    picker.delegate = Files(onEnd).also { listening = it }
    Screen.show(picker)
}

object ActivityResultContracts {
    class OpenMultipleDocuments : ActivityResultContract<Array<String>, List<Uri>>() {
        override fun launch(input: Array<String>, onResult: (List<Uri>) -> Unit) = choose(input, true) { urls -> onResult(urls.map(Bookmarks::of)) }
    }
    class OpenDocument : ActivityResultContract<Array<String>, Uri?>() {
        override fun launch(input: Array<String>, onResult: (Uri?) -> Unit) = choose(input, false) { urls -> onResult(urls.firstOrNull()?.let(Bookmarks::of)) }
    }
    /** Puts an empty file where the reader wants it; what belongs in it is written there afterwards. */
    class CreateDocument(@Suppress("UNUSED_PARAMETER") type: String) : ActivityResultContract<String, Uri?>() {
        override fun launch(input: String, onResult: (Uri?) -> Unit) {
            val file = File(NSTemporaryDirectory(), input).apply { writeText("") }
            val picker = UIDocumentPickerViewController(forExportingURLs = listOf(NSURL.fileURLWithPath(file.path)), asCopy = true)
            picker.delegate = Files { urls -> onResult(urls.firstOrNull()?.let(Bookmarks::of)) }.also { listening = it }
            Screen.show(picker)
        }
    }
    class RequestPermission : ActivityResultContract<String, Boolean>() {
        override fun launch(input: String, onResult: (Boolean) -> Unit) = AVAudioSession.sharedInstance().requestRecordPermission { yes -> dispatch_async(dispatch_get_main_queue()) { onResult(yes) } }
    }
    class PickVisualMedia : ActivityResultContract<PickVisualMediaRequest, Uri?>() {
        object ImageOnly
        override fun launch(input: PickVisualMediaRequest, onResult: (Uri?) -> Unit) {
            val picker = PHPickerViewController(PHPickerConfiguration().apply { filter = PHPickerFilter.imagesFilter(); selectionLimit = 1 })
            picker.delegate = object : NSObject(), PHPickerViewControllerDelegateProtocol {
                override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
                    listening = null
                    picker.dismissViewControllerAnimated(true, null)
                    val provider: NSItemProvider = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider ?: return onResult(null)
                    provider.loadDataRepresentationForContentType(UTTypeImage) { data, _ ->
                        val uri = data?.let { UIImage(data = it) }?.let(::upright)
                        dispatch_async(dispatch_get_main_queue()) { onResult(uri) }
                    }
                }
            }.also { listening = it }
            Screen.show(picker)
        }

        /** Photos arrive in formats and turned in ways that only Apple reads; an ordinary JPEG is made of them. */
        private fun upright(image: UIImage): Uri? {
            val drawn = UIGraphicsImageRenderer(size = image.size).imageWithActions { image.drawInRect(image.size.useContents { platform.CoreGraphics.CGRectMake(0.0, 0.0, width, height) }) }
            val file = File(NSTemporaryDirectory(), "picture-${java.util.UUID.randomUUID()}.jpg")
            return if (UIImageJPEGRepresentation(drawn, 0.9)?.writeToFile(file.path, true) == true) Uri.fromFile(file) else null
        }
    }
}
