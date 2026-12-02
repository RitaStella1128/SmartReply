package app.rei.smartreply.spike

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Append-only human-readable log: filesDir/spike-log.txt + Logcat tag "Spike". */
object SpikeLog {
    const val TAG = "Spike"
    private const val FILE = "spike-log.txt"
    private val lock = Any()

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE)

    fun ts(millis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(millis))

    /** Writes one timestamped block. */
    fun block(ctx: Context, header: String, body: String) {
        val text = buildString {
            append("==== ").append(ts()).append(' ').append(header).append('\n')
            if (body.isNotEmpty()) append(body.trimEnd()).append('\n')
        }
        Log.i(TAG, if (body.isEmpty()) header else "$header\n$body")
        synchronized(lock) {
            try {
                file(ctx).appendText(text)
            } catch (e: Exception) {
                Log.e(TAG, "log write failed", e)
            }
        }
    }

    fun line(ctx: Context, msg: String) = block(ctx, msg, "")

    fun readAll(ctx: Context): String = synchronized(lock) {
        val f = file(ctx)
        if (f.exists()) f.readText() else ""
    }

    fun tail(ctx: Context, maxLines: Int = 400): String {
        val lines = readAll(ctx).lines()
        return lines.takeLast(maxLines).joinToString("\n")
    }

    fun clear(ctx: Context) = synchronized(lock) {
        try {
            file(ctx).writeText("")
        } catch (e: Exception) {
            Log.e(TAG, "log clear failed", e)
        }
    }
}
