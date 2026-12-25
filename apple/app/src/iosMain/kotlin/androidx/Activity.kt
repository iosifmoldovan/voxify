@file:Suppress("unused", "UNUSED_PARAMETER", "ComposableNaming")

package androidx.activity.compose

import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** There is no back button on Apple devices. */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {}

class ManagedActivityResultLauncher<I, O>(private val contract: ActivityResultContract<I, O>, private val onResult: (O) -> Unit) {
    fun launch(input: I) = contract.launch(input, onResult)
}

@Composable
fun <I, O> rememberLauncherForActivityResult(contract: ActivityResultContract<I, O>, onResult: (O) -> Unit): ManagedActivityResultLauncher<I, O> {
    val now by rememberUpdatedState(onResult)
    return remember { ManagedActivityResultLauncher(contract) { now(it) } }
}
