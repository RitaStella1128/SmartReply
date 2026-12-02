package app.rei.smartreply

import android.content.Context
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Pipeline: Beeper notification -> ingest -> debounce (8s) -> generation -> candidate notification.
 * Threads: [scheduler] (ingest, debounce, expiry, idle-unload timers), [jobExec] (generation jobs, sequential),
 * [modelExec] (ALL engine calls, single thread => no concurrent conversations).
 */
object Coordinator {
    const val DEBOUNCE_MS = 8_000L
    const val GENERATION_TIMEOUT_MS = 30_000L
    const val ENGINE_LOAD_TIMEOUT_MS = 180_000L   // first-call engine init (not counted in the 30s budget)
    const val CANDIDATE_EXPIRE_MS = 30 * 60_000L

    val scheduler = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sr-scheduler") }
    private val jobExec = Executors.newSingleThreadExecutor { r -> Thread(r, "sr-job") }
    val modelExec = Executors.newSingleThreadExecutor { r -> Thread(r, "sr-model") }

    private val pending = ConcurrentHashMap<String, ScheduledFuture<*>>()
    /** Last snapshot a generation was scheduled for, per conv (ignores Beeper re-posts with no new incoming message). */
    private val lastScheduled = ConcurrentHashMap<String, Snapshot>()
    /** v1.2: last seen newest incoming TALK per conv; a change means real talk arrived (invalidates candidates). */
    private val lastTalk = ConcurrentHashMap<String, Snapshot>()
    /** Currently shown generation id per conv (for expiry). */
    private val shownGen = ConcurrentHashMap<String, Long>()
    private var idleUnload: ScheduledFuture<*>? = null

    /** UI refresh hook; invoked on arbitrary threads. */
    @Volatile var onChange: (() -> Unit)? = null

    private lateinit var app: Context

    fun init(ctx: Context) { app = ctx.applicationContext }

    private fun changed() = onChange?.invoke()

    // ---------- listener events (called on listener thread; work moves to scheduler)
    fun onListenerConnected(active: Array<StatusBarNotification>) = scheduler.execute {
        try {
            var n = 0
            active.filter { it.packageName == Parsed.BEEPER_PKG }.forEach { sbn ->
                val p = Parsed.parseSafe(sbn) ?: return@forEach
                if (p.eligible) {
                    n += Store.ingest(p)
                    p.newestIncoming()?.let { lastScheduled.putIfAbsent(p.convKey!!, it) }
                    p.newestIncomingTalk()?.let { lastTalk.putIfAbsent(p.convKey!!, it) }
                }
            }
            Store.retention()
            AppLog.line("LISTENER-CONNECTED active=${active.size} ingestedNew=$n")
            changed()
        } catch (e: Exception) {
            AppLog.error("CONNECT-INGEST failed", e)
        }
    }

    fun onPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != Parsed.BEEPER_PKG) return
        val p = Parsed.parseSafe(sbn) ?: return
        scheduler.execute {
            try { handlePosted(p) } catch (e: Exception) { AppLog.error("POSTED handling failed", e) }
        }
    }

    private fun handlePosted(p: Parsed) {
        if (!p.eligible) {
            AppLog.line("POSTED skip key=${p.sbn.key} reason=${p.reason()}")
            return
        }
        val key = p.convKey!!
        val added = Store.ingest(p)
        Store.retention()
        val snap = p.newestIncoming()
        val talk = p.newestIncomingTalk()
        val newest = p.allMessages.lastOrNull()
        val grp = if (p.isGroup) " group=true official=${p.officialGroup} heuristic=${p.heuristicGroup} " +
            "title=\"${p.title}\" conversationTitle=\"${p.conversationTitle}\"" else ""
        AppLog.line("POSTED $key msgs=${p.allMessages.size} new=$added newestMine=${p.newestIsMine()}" +
            " newestBody=${ReactionClassifier.trunc(newest?.text)} newestNonTalk=${newest?.nonTalk}$grp")
        changed()
        if (snap == null) return
        if (p.newestIsMine()) {
            // User already replied (here or elsewhere): old candidates are moot, nothing to generate.
            cancelConv(key, "newest-is-mine")
            return
        }
        if (lastScheduled[key] == snap) {
            AppLog.line("POSTED $key same snapshot (re-post) -> keep current candidates")
            return
        }
        lastScheduled[key] = snap
        if (talk != lastTalk[key]) {
            // New incoming talk invalidates old candidates.
            cancelConv(key, "new-message")
        } else {
            // Only non-talk (reactions/media-only) since last talk: keep shown candidates; the fire-time gate decides (GEN-SKIP if no new talk).
            pending.remove(key)?.cancel(false)
            AppLog.line("POSTED $key non-talk-only update -> keep current candidates")
        }
        if (talk != null) lastTalk[key] = talk
        pending[key] = scheduler.schedule({
            pending.remove(key)
            jobExec.execute { runGeneration(key, manual = false) }
        }, DEBOUNCE_MS, TimeUnit.MILLISECONDS)
    }

    fun onRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName != Parsed.BEEPER_PKG) return
        val p = Parsed.parseSafe(sbn) ?: return
        val key = p.convKey ?: return
        if (!p.isMessagingStyle) return
        scheduler.execute { cancelConv(key, "beeper-removed") }
    }

    private fun cancelConv(key: String, reason: String) {
        val had = pending.remove(key)?.cancel(false) == true
        val shown = shownGen.remove(key) != null
        Presenter.cancelCandidate(key)
        if (had || shown) AppLog.line("CANCEL $key reason=$reason pendingJob=$had candidates=$shown")
    }

    /** Called by Sender after a successful send / discard. */
    fun candidateConsumed(key: String) {
        shownGen.remove(key)
        Presenter.cancelCandidate(key)
    }

    // ---------- generation
    /** Manual trigger from UI: same job, no debounce. */
    fun generateNow(key: String) {
        pending.remove(key)?.cancel(false)
        jobExec.execute { runGeneration(key, manual = true) }
    }

    private fun runGeneration(key: String, manual: Boolean) {
        val tag = if (manual) "GEN(manual)" else "GEN"
        try {
            // v1.2 gate: auto generation needs incoming TALK newer than last_gen_snapshot_time (non-talk-only: reactions/media-only => skip).
            // Manual trigger targets the newest talk regardless of the baseline.
            val snap = if (manual) {
                Store.newestIncomingTalk(key) ?: run { AppLog.line("$tag $key abort: no incoming talk"); return }
            } else {
                Store.newestNewTalk(key) ?: run { AppLog.line("GEN-SKIP $key reason=no_new_talk"); return }
            }
            if (!ModelManager.isAvailable()) { AppLog.line("$tag $key abort: model not ready (${ModelManager.state})"); return }
            val group = Store.isGroup(key)
            val tone = Store.getTone(key)
            val style = AppSettings.stylePrompt
            val styleLen = AppSettings.styleLen()
            val system = Prompt.build(tone, Store.recentSent(key, Prompt.STYLE_EXAMPLES), group, style)
            val hist = Store.history(key, Prompt.HISTORY_MAX_MESSAGES)
            val user = if (group) Prompt.userGroup(hist) else Prompt.user(hist)
            val t0 = System.currentTimeMillis()
            val raw = callModel(system, user) ?: run { AppLog.line("$tag $key abort: model call failed/timeout"); return }
            val cands = Prompt.parse(raw)
            AppLog.block("$tag $key done in ${System.currentTimeMillis() - t0}ms backend=${ModelManager.backendName} tone=$tone group=$group styleLen=$styleLen", "raw:\n$raw\nparsed=$cands")
            if (cands.size < 2) { AppLog.line("$tag $key abort: only ${cands.size} valid candidates"); return }
            // A newer incoming message arrived while generating -> these candidates are stale.
            if (Store.newestIncomingTalk(key) != snap) { AppLog.line("$tag $key abort: snapshot changed during generation"); return }
            if (!manual && lastTalk[key] != null && lastTalk[key] != snap) { AppLog.line("$tag $key abort: superseded"); return }
            val genId = Store.insertGeneration(key, snap, cands)
            val title = Store.conversations().firstOrNull { it.convKey == key }?.title ?: key.removePrefix("conv:").removePrefix("grp:")
            if (Presenter.show(key, title, genId, snap.body, cands)) {
                Store.event("shown", key)
                Store.advanceGenBaseline(key, snap.time)
                shownGen[key] = genId
                scheduler.schedule({
                    if (shownGen.remove(key, genId)) {
                        Presenter.cancelCandidate(key)
                        AppLog.line("EXPIRE $key gen=$genId")
                    }
                }, CANDIDATE_EXPIRE_MS, TimeUnit.MILLISECONDS)
            }
            changed()
        } catch (e: Exception) {
            AppLog.error("$tag $key failed", e)
        }
    }

    /** Runs on jobExec: engine load (long budget) then generation (30s budget) on modelExec. Returns null on failure. */
    fun callModel(system: String, user: String): String? {
        try {
            modelExec.submit<Unit> { ModelManager.ensureEngine() }.get(ENGINE_LOAD_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            AppLog.error("ENGINE load failed", e.cause ?: e)
            changed()
            return null
        }
        val f = modelExec.submit<String> { ModelManager.generate(system, user) }
        return try {
            f.get(GENERATION_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            AppLog.line("GEN TIMEOUT after ${GENERATION_TIMEOUT_MS}ms -> cancelProcess")
            ModelManager.cancelActive()
            f.cancel(false)
            null
        } catch (e: Exception) {
            AppLog.error("GEN model error", e.cause ?: e)
            null
        } finally {
            scheduleIdleUnload()
        }
    }

    @Synchronized
    private fun scheduleIdleUnload() {
        idleUnload?.cancel(false)
        idleUnload = scheduler.schedule({
            modelExec.execute { ModelManager.unload("idle ${ModelManager.IDLE_UNLOAD_MS}ms"); changed() }
        }, ModelManager.IDLE_UNLOAD_MS, TimeUnit.MILLISECONDS)
    }

    /** UI sample test (bypasses debounce/store). Callback receives candidates or an error string. */
    fun sampleTest(group: Boolean = false, tone: String = Prompt.TONE_NEUTRAL, stylePrompt: String = AppSettings.stylePrompt, cb: (List<String>?, String) -> Unit) = jobExec.execute {
        val system = Prompt.build(tone, emptyList(), group, stylePrompt)
        val styleLen = if (stylePrompt.isBlank()) 0 else stylePrompt.length
        val user = if (group) Prompt.userGroup(Prompt.SAMPLE_GROUP_HISTORY) else Prompt.user(Prompt.SAMPLE_HISTORY)
        val marker = if (group) "SAMPLE-GROUP" else "SAMPLE-TEST"
        val t0 = System.currentTimeMillis()
        val raw = callModel(system, user)
        val ms = System.currentTimeMillis() - t0
        if (raw == null) { cb(null, "生成失敗（ログ参照）"); return@execute }
        val cands = Prompt.parse(raw)
        AppLog.block("$marker ${ms}ms backend=${ModelManager.backendName} tone=$tone styleLen=$styleLen", "raw:\n$raw\nparsed=$cands")
        cb(cands, "${ms}ms / ${ModelManager.backendName} / tone=$tone")
    }

    fun deleteModel() = modelExec.execute { ModelManager.deleteModel(); changed() }

    fun clearAll() = scheduler.execute {
        pending.values.forEach { it.cancel(false) }
        pending.clear(); lastScheduled.clear(); lastTalk.clear(); shownGen.clear()
        Store.clearAll()
        Presenter.cancelAll()
        AppLog.line("DATA CLEARED")
        changed()
    }
}
