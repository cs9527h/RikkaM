package me.rerere.rikkahub.ui.pages.stats

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 用量 CSV 的保存与分享。
 *
 * 和通用 JSON 导出分开：这里必须是 `text/csv`，且不再包一层 ExportData 信封，
 * 保存下来的文件可以直接用表格软件打开。
 */
@Stable
class UsageCsvExportState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val createDocumentLauncher: ManagedActivityResultLauncher<String, Uri?>,
) {
    private var pendingCsv: String? = null

    fun save(csv: String, fileName: String) {
        pendingCsv = csv
        createDocumentLauncher.launch(fileName)
    }

    internal fun writeTo(uri: Uri) {
        val csv = pendingCsv ?: return
        scope.launch(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                output.write(csv.toByteArray())
            }
        }
    }

    fun share(csv: String, fileName: String) {
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "export").apply { mkdirs() }
                val file = File(dir, fileName)
                file.writeText(csv)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(Intent.createChooser(intent, null))
            }
        }
    }
}

@Composable
fun rememberUsageCsvExportState(): UsageCsvExportState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UsageCsvExportState?>(null) }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        uri?.let { state?.writeTo(it) }
    }
    return remember {
        UsageCsvExportState(context, scope, launcher).also { state = it }
    }
}
