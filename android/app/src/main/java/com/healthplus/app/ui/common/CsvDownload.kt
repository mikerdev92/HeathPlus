package com.healthplus.app.ui.common

import android.app.Dialog
import android.content.Intent
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.kit.UiColors
import kotlinx.coroutines.launch
import java.io.File

/**
 * A CSV download for a page: a sheet with Save as file and Share, then the file is fetched and saved through the
 * system's "Save as" picker or handed to another app. Create it as a field of the fragment (it registers for the
 * picker's result).
 */
class CsvDownload(private val fragment: Fragment) {
    private var pending: ByteArray? = null
    private var sheet: Dialog? = null
    private val saver = fragment.registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val bytes = pending
        pending = null
        val ctx = fragment.context
        if (uri == null || bytes == null || ctx == null) return@registerForActivityResult
        val ok = runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null }.getOrDefault(false)
        Toast.makeText(ctx, if (ok) R.string.op_dl_saved else R.string.op_dl_failed, Toast.LENGTH_SHORT).show()
    }

    /** Asks Save or Share for [fileName], then runs [fetch]. */
    fun offer(fileName: String, title: String? = null, fetch: suspend () -> ApiResult<ByteArray>) {
        val ctx = fragment.requireContext()
        val content = ctx.vertical {
            padDp(0, 12, 0, 16)
            addView(ctx.text(title ?: fileName, 17, UiColors.Title, bold = true, maxLines = 2) { padDp(16, 4, 16, 8) })
            addView(ctx.sheetRow(R.drawable.ic_tb_download, ctx.getString(R.string.op_dl_save)) { sheet?.dismiss(); run(fileName, false, fetch) })
            addView(ctx.sheetRow(R.drawable.ic_tb_share, ctx.getString(R.string.op_dl_share)) { sheet?.dismiss(); run(fileName, true, fetch) })
        }
        sheet = ctx.bottomSheet(content) { sheet = null }
    }

    /** Closes the sheet (call from onDestroyView). */
    fun dismiss() { sheet?.dismiss(); sheet = null }

    private fun run(fileName: String, share: Boolean, fetch: suspend () -> ApiResult<ByteArray>) {
        val ctx = fragment.requireContext()
        Toast.makeText(ctx, R.string.op_dl_working, Toast.LENGTH_SHORT).show()
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val r = fetch()
            val c = fragment.context ?: return@launch
            when (r) {
                is ApiResult.Failure -> Toast.makeText(c, r.messageRes(), Toast.LENGTH_LONG).show()
                is ApiResult.Success -> if (share) share(fileName, r.data) else { pending = r.data; saver.launch(fileName) }
            }
        }
    }

    private fun share(fileName: String, bytes: ByteArray) {
        val ctx = fragment.requireContext()
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, fileName).apply { writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            fragment.startActivity(Intent.createChooser(send, ctx.getString(R.string.op_dl_share)))
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(ctx, R.string.op_dl_no_app, Toast.LENGTH_SHORT).show()
        }
    }
}
