package com.walksim.app.ui.common

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.walksim.app.AppContainer
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class CreateTypedDocument : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.second)
            .putExtra(Intent.EXTRA_TITLE, input.first)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        intent?.data.takeIf { resultCode == Activity.RESULT_OK }
}

class FileSaver internal constructor(private val c: AppContainer) {
    private class Request(val labelRes: Int, val doneRes: Int, val write: suspend (OutputStream) -> Unit)

    private var pending: Request? = null
    internal var openPicker: ((Pair<String, String>) -> Unit)? = null

    fun save(name: String, mime: String, labelRes: Int, doneRes: Int, write: suspend (OutputStream) -> Unit) {
        pending = Request(labelRes, doneRes, write)
        openPicker?.invoke(name to mime)
    }

    internal fun onPicked(uri: Uri?) {
        val request = pending ?: return
        pending = null
        if (uri == null) return
        c.runBusy(request.labelRes, request.doneRes, { com.walksim.app.R.string.export_failed }) {
            withContext(Dispatchers.IO) {
                val out = c.app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot write $uri")
                out.use { request.write(it) }
            }
        }
    }
}

@Composable
fun rememberFileSaver(c: AppContainer): FileSaver {
    val saver = remember(c) { FileSaver(c) }
    val current = rememberUpdatedState(saver)
    val launcher = rememberLauncherForActivityResult(CreateTypedDocument()) { uri -> current.value.onPicked(uri) }
    saver.openPicker = { launcher.launch(it) }
    return saver
}
