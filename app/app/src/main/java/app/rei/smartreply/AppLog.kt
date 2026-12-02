package app.rei.smartreply

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Append-only human-readable log: filesDir/app-log.txt + Logcat tag "SmartReply" (spike SpikeLog pattern). */
object AppLog {
    const val TAG = "SmartReply"
    private const val FILE = "app-log.txt"
    private const val MAX_BYTES = 2L * 1024 * 1024   // rotate: keep newest half when exceeded
    private val lock = Any()
    private lateinit var app: Context

    fun init(ctx: Context) { app = ctx.applicationContext }

    private fun file() = File(app.filesDir, FILE)

    fun ts(millis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(millis))

    fun block(header: String, body: String = "") {
        val text = buildString {
            append("==== ").append(ts()).append(' ').append(header).append('\n')
            if (body.isNotEmpty()) append(body.trimEnd()).append('\n')
        }
        Log.i(TAG, if (body.isEmpty()) header else "$header\n$body")
        synchronized(lock) {
            try {
                val f = file()
                f.appendText(text)
                if (f.length() > MAX_BYTES) {
                    val all = f.readText()
                    f.writeText(all.substring(all.length / 2))
                }
                Unit
            } catch (e: Exception) {
                Log.e(TAG, "log write failed", e)
            }
        }
    }

    fun line(msg: String) = block(msg)

    fun error(msg: String, t: Throwable) =
        block("$msg: ${t.javaClass.name}: ${t.message}", t.stackTrace.firstOrNull()?.let { "  at $it" } ?: "")

    fun readAll(): String = synchronized(lock) {
        val f = file()
        if (f.exists()) f.readText() else ""
    }

    fun tail(maxLines: Int = 300): String = readAll().lines().takeLast(maxLines).joinToString("\n")

    fun clear() = synchronized(lock) {
        try { file().writeText("") } catch (e: Exception) { Log.e(TAG, "log clear failed", e) }
    }
}
