package com.qblite.app.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class SafStorageHelper(private val context: Context) {

    fun defaultDownloadDirectory(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val dir = File(base, "QbLite")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun ensureWritableDirectory(path: String): File {
        val requested = if (path.isBlank()) defaultDownloadDirectory() else File(path)
        if (canWriteDirectory(requested)) {
            return requested
        }
        val fallback = defaultDownloadDirectory()
        if (!fallback.exists()) fallback.mkdirs()
        return fallback
    }

    fun canWriteDirectory(dir: File): Boolean {
        return try {
            if (!dir.exists() && !dir.mkdirs()) return false
            if (!dir.isDirectory || !dir.canWrite()) return false
            val probe = File(dir, ".qblite_write_test_${System.nanoTime()}")
            val ok = probe.createNewFile()
            if (ok) probe.delete()
            ok
        } catch (_: Exception) {
            false
        }
    }

    fun persistTreePermission(treeUri: Uri) {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: Exception) {
            // Some providers do not grant persistable permissions.
        }
    }

    /**
     * Attempts to resolve a SAF tree URI (e.g., from OpenDocumentTree) into a direct filesystem
     * path usable by libtorrent. Returns null if the URI is not backed by a directly accessible
     * local path (in which case callers can guide the user or copy completed files to SAF).
     */
    fun resolveTreeUriToPath(treeUri: Uri): String? {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val path = when {
                docId.startsWith("primary:") -> {
                    val rel = docId.removePrefix("primary:")
                    File(Environment.getExternalStorageDirectory(), rel).absolutePath
                }
                docId.startsWith("raw:") -> docId.removePrefix("raw:")
                else -> {
                    val split = docId.split(":", limit = 2)
                    if (split.size == 2) {
                        val candidate = File("/storage/${split[0]}/${split[1]}")
                        if (candidate.exists()) candidate.absolutePath else null
                    } else {
                        null
                    }
                }
            }
            if (path != null && canWriteDirectory(File(path))) path else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Returns a user-facing resolution explaining whether the selected folder can be used
     * directly by libtorrent or falls back to app storage with SAF export guidance.
     */
    fun resolveOrFallbackPath(treeUri: Uri): FolderResolution {
        persistTreePermission(treeUri)
        val direct = resolveTreeUriToPath(treeUri)
        if (direct != null) {
            return FolderResolution(
                path = direct,
                usedFallback = false,
                message = direct
            )
        }
        val doc = DocumentFile.fromTreeUri(context, treeUri)
        val displayName = doc?.name ?: treeUri.toString()
        val fallback = defaultDownloadDirectory().absolutePath
        return FolderResolution(
            path = fallback,
            usedFallback = true,
            message = "Folder \"$displayName\" is SAF-only under Android scoped storage; using $fallback"
        )
    }

    fun readTorrentBytes(uri: Uri): Result<ByteArray> = runCatching {
        when (uri.scheme?.lowercase()) {
            "http", "https" -> downloadUrlBytes(uri.toString())
            "file" -> {
                val path = uri.path ?: error("Empty file path")
                FileInputStream(File(path)).use { readBounded(it) }
            }
            else -> {
                context.contentResolver.openInputStream(uri)?.use { readBounded(it) }
                    ?: error("Unable to open URI: $uri")
            }
        }
    }

    fun downloadUrlBytes(urlString: String, maxBytes: Int = MAX_TORRENT_BYTES): ByteArray {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "QbLite/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("HTTP $code downloading $urlString")
            }
            return conn.inputStream.use { readBounded(it, maxBytes) }
        } finally {
            conn.disconnect()
        }
    }

    private fun readBounded(input: InputStream, maxBytes: Int = MAX_TORRENT_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                error("File exceeds maximum size of ${maxBytes / (1024 * 1024)} MiB")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    data class FolderResolution(
        val path: String,
        val usedFallback: Boolean,
        val message: String
    )

    companion object {
        private const val MAX_TORRENT_BYTES = 16 * 1024 * 1024
    }
}
