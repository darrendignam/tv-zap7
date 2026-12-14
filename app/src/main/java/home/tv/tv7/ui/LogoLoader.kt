package home.tv.tv7.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Channel logos, kept in memory and on disk: 242 small PNGs that rarely change. */
class LogoLoader(private val scope: CoroutineScope, private val dir: File, private val userAgent: String) {
    private val memory = object : LruCache<String, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val downloads = Semaphore(PARALLEL_DOWNLOADS)

    fun load(url: String?, into: ImageView) {
        into.tag = url
        if (url == null) {
            into.setImageDrawable(null)
            return
        }
        memory.get(url)?.let {
            into.setImageBitmap(it)
            return
        }
        into.setImageDrawable(null)
        scope.launch {
            val bitmap = bitmap(url) ?: return@launch
            if (into.tag == url) into.setImageBitmap(bitmap)
        }
    }

    private suspend fun bitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        memory.get(url)?.let { return@withContext it }
        val file = File(dir, sha1(url))
        val bytes = if (file.isFile) file.readBytes() else downloads.withPermit { download(url, file) } ?: return@withContext null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { memory.put(url, it) }
    }

    /** Null when the logo cannot be fetched: the row shows its name without one. */
    private fun download(url: String, file: File): ByteArray? = try {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", userAgent)
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                null
            } else {
                val bytes = connection.inputStream.use { it.readBytes() }
                dir.mkdirs()
                val temporary = File(dir, "${file.name}.tmp")
                temporary.writeBytes(bytes)
                temporary.renameTo(file)
                bytes
            }
        } finally {
            connection.disconnect()
        }
    } catch (failure: IOException) {
        null
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val MEMORY_BYTES = 12 * 1024 * 1024
        const val PARALLEL_DOWNLOADS = 4
        const val TIMEOUT_MS = 15_000
    }
}
