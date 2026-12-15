package me.rerere.rikkahub.data.files

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 把用户显式选择的一个项目成果快照写入应用缓存，再通过 FileProvider 分享。
 *
 * 边界：
 * - 只写当前这一份快照，不打包 `.rikkahub` 或工作区其他文件；
 * - 文件名走 [ProjectArtifactSharePolicy]，扩展名白名单外降级为 .txt；
 * - 缓存目录最多保留 3 份，避免长期占用空间；
 * - 分享是用户点击触发的一次性动作，不进入后台队列、不自动重试。
 */
object ProjectArtifactSharing {
    private const val CACHE_DIR = "project-artifact-share"
    private const val MAX_CACHED_FILES = 3

    suspend fun share(
        context: Context,
        title: String,
        sourcePath: String,
        text: String,
    ) {
        ProjectArtifactSharePolicy.rejectionReason(text)?.let { error(it) }
        val fileName = ProjectArtifactSharePolicy.fileName(title, sourcePath)
        val uri = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, CACHE_DIR)
            check(dir.exists() || dir.mkdirs()) { "无法创建分享缓存目录" }
            prune(dir)
            val target = File(dir, "${System.currentTimeMillis()}-$fileName")
            check(target.canonicalFile.toPath().startsWith(dir.canonicalFile.toPath())) { "非法的分享文件名" }
            target.writeText(text, Charsets.UTF_8)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, title)
            clipData = ClipData.newUri(context.contentResolver, fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "分享项目成果").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun prune(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
        files.drop(MAX_CACHED_FILES - 1).forEach { it.delete() }
    }
}
