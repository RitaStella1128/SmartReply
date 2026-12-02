package app.rei.smartreply

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Model file lifecycle (download/import/delete) + LiteRT-LM engine (one per process).
 * Engine calls (ensureEngine/generate/unload) must be invoked from Coordinator.modelExec only (serialized).
 */
object ModelManager {
    const val MODEL_FILE = "gemma-4-E2B-it.litertlm"
    const val MODEL_URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
    const val MODEL_SIZE_LABEL = "約2.58GB"
    const val IDLE_UNLOAD_MS = 600_000L   // close engine 10 min after last generation

    sealed class State {
        object None : State() { override fun toString() = "NONE" }
        data class Downloading(val pct: Int, val label: String) : State() { override fun toString() = "DOWNLOADING($pct%)" }
        object Ready : State() { override fun toString() = "READY" }
        object Loading : State() { override fun toString() = "LOADING" }
        data class Loaded(val backend: String) : State() { override fun toString() = "LOADED($backend)" }
        data class Error(val msg: String) : State() { override fun toString() = "ERROR($msg)" }
    }

    @Volatile var state: State = State.None
        private set
    /** UI hook; invoked on arbitrary threads. */
    @Volatile var listener: ((State) -> Unit)? = null

    private lateinit var app: Context
    private val ioExec = Executors.newSingleThreadExecutor { r -> Thread(r, "sr-model-io") }
    @Volatile private var cancelRequested = false
    private var engine: Engine? = null
    @Volatile private var activeConversation: Conversation? = null
    @Volatile var backendName: String? = null
        private set

    fun init(ctx: Context) {
        app = ctx.applicationContext
        File(app.filesDir, "models").mkdirs()
        setState(if (modelFile().exists()) State.Ready else State.None)
    }

    fun modelFile() = File(File(app.filesDir, "models"), MODEL_FILE)
    private fun partFile() = File(File(app.filesDir, "models"), "$MODEL_FILE.part")

    /** File present and not being written. */
    fun isAvailable(): Boolean = modelFile().exists() && state !is State.Downloading

    private fun setState(s: State) {
        state = s
        listener?.invoke(s)
    }

    private fun restingState(): State = if (modelFile().exists()) State.Ready else State.None

    // ---------- download / import / delete
    fun download() {
        if (state is State.Downloading) return
        cancelRequested = false
        setState(State.Downloading(0, "開始中"))
        ioExec.execute {
            try {
                downloadBlocking()
            } catch (e: Exception) {
                AppLog.error("MODEL DOWNLOAD FAILED", e)
                setState(if (cancelRequested) restingState() else State.Error("ダウンロード失敗: ${e.message}"))
            }
        }
    }

    fun cancelDownload() { cancelRequested = true }

    private fun downloadBlocking() {
        val part = partFile()
        var url = URL(MODEL_URL)
        var conn: HttpURLConnection
        var redirects = 0
        val resumeFrom = if (part.exists()) part.length() else 0L
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 30_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "SmartReply/1.0")
                if (resumeFrom > 0) setRequestProperty("Range", "bytes=$resumeFrom-")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: throw IllegalStateException("redirect without Location")
                conn.disconnect()
                url = URL(url, loc)
                if (++redirects > 8) throw IllegalStateException("too many redirects")
                continue
            }
            if (code != 200 && code != 206) throw IllegalStateException("HTTP $code")
            break
        }
        val append = conn.responseCode == 206
        val already = if (append) resumeFrom else 0L
        val total = conn.contentLengthLong.let { if (it > 0) it + already else -1L }
        AppLog.line("MODEL DOWNLOAD start http=${conn.responseCode} resumeFrom=$already total=$total")
        conn.inputStream.use { input -> copyWithProgress(input, FileOutputStream(part, append), already, total) }
        conn.disconnect()
        finishFile(part, total)
    }

    fun import(uri: Uri) {
        if (state is State.Downloading) return
        cancelRequested = false
        setState(State.Downloading(0, "取り込み中"))
        ioExec.execute {
            try {
                val cr = app.contentResolver
                val size = cr.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
                } ?: -1L
                val part = partFile()
                part.delete()
                AppLog.line("MODEL IMPORT start uri=$uri size=$size")
                val input = cr.openInputStream(uri) ?: throw IllegalStateException("openInputStream null")
                input.use { copyWithProgress(it, FileOutputStream(part, false), 0L, size) }
                finishFile(part, size)
            } catch (e: Exception) {
                AppLog.error("MODEL IMPORT FAILED", e)
                partFile().delete()
                setState(if (cancelRequested) restingState() else State.Error("取り込み失敗: ${e.message}"))
            }
        }
    }

    private fun copyWithProgress(input: InputStream, out: FileOutputStream, start: Long, total: Long) {
        out.use { o ->
            val buf = ByteArray(1 shl 16)
            var done = start
            var lastPct = -1
            while (true) {
                if (cancelRequested) throw InterruptedException("cancelled")
                val n = input.read(buf)
                if (n < 0) break
                o.write(buf, 0, n)
                done += n
                val pct = if (total > 0) ((done * 100) / total).toInt() else 0
                if (pct != lastPct) {
                    lastPct = pct
                    setState(State.Downloading(pct, "${done / (1024 * 1024)}MB / ${if (total > 0) "${total / (1024 * 1024)}MB" else "?"}"))
                }
            }
        }
    }

    private fun finishFile(part: File, expected: Long) {
        if (expected > 0 && part.length() != expected) throw IllegalStateException("size mismatch ${part.length()} != $expected")
        val dst = modelFile()
        dst.delete()
        if (!part.renameTo(dst)) throw IllegalStateException("rename failed")
        AppLog.line("MODEL FILE READY bytes=${dst.length()}")
        setState(State.Ready)
    }

    /** Must run on Coordinator.modelExec (engine must be closed first). */
    fun deleteModel() {
        unload("delete")
        modelFile().delete()
        partFile().delete()
        AppLog.line("MODEL DELETED")
        setState(State.None)
    }

    // ---------- engine (call only on Coordinator.modelExec)
    @Synchronized
    fun ensureEngine(): Engine {
        engine?.let { return it }
        if (!modelFile().exists()) throw IllegalStateException("model file missing")
        setState(State.Loading)
        val cache = File(app.cacheDir, "litert").apply { mkdirs() }.absolutePath
        val path = modelFile().absolutePath
        val t0 = System.currentTimeMillis()
        var gpuErr: Throwable? = null
        val e: Engine = try {
            Engine(EngineConfig(modelPath = path, backend = Backend.GPU(), cacheDir = cache)).also {
                try { it.initialize() } catch (t: Throwable) { runCatching { it.close() }; throw t }
            }.also { backendName = "GPU" }
        } catch (t: Throwable) {
            gpuErr = t
            AppLog.error("ENGINE GPU init failed, falling back to CPU", t)
            try {
                Engine(EngineConfig(modelPath = path, backend = Backend.CPU(), cacheDir = cache)).also {
                    try { it.initialize() } catch (t2: Throwable) { runCatching { it.close() }; throw t2 }
                }.also { backendName = "CPU" }
            } catch (t2: Throwable) {
                AppLog.error("ENGINE CPU init failed", t2)
                val first = t2.stackTrace.firstOrNull()?.toString() ?: ""
                setState(State.Error("エンジン初期化失敗 GPU=${gpuErr.message} / CPU=${t2.message} @ $first"))
                throw t2
            }
        }
        engine = e
        AppLog.line("ENGINE LOADED backend=$backendName in ${System.currentTimeMillis() - t0}ms")
        setState(State.Loaded(backendName!!))
        return e
    }

    /** Blocking generation. One conversation per call, closed afterwards; engine stays. */
    fun generate(system: String, user: String): String {
        val e = ensureEngine()
        val cfg = ConversationConfig(
            systemInstruction = Contents.of(system),
            samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.8),
        )
        val conv = e.createConversation(cfg)
        activeConversation = conv
        try {
            return messageText(conv.sendMessage(user))
        } finally {
            activeConversation = null
            runCatching { conv.close() }
        }
    }

    /** Abort an in-flight generation (used on timeout). Safe from any thread. */
    fun cancelActive() {
        activeConversation?.let { runCatching { it.cancelProcess() } }
    }

    private fun messageText(m: Message): String {
        val texts = m.contents.contents.filterIsInstance<Content.Text>().map { it.text }
        return if (texts.isNotEmpty()) texts.joinToString("") else m.toString()
    }

    @Synchronized
    fun unload(reason: String) {
        val e = engine ?: return
        engine = null
        runCatching { e.close() }
        AppLog.line("ENGINE UNLOADED reason=$reason")
        if (state is State.Loaded || state is State.Loading) setState(restingState())
    }
}
