package app.rei.smartreply

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.RemoteInput

/** Receives the chip choice from the candidate notification. */
class SendReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_CONV_KEY = "conv_key"
        const val EXTRA_GENERATION_ID = "generation_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val chosen = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Presenter.KEY_CHOICE)?.toString() ?: return
        val convKey = intent.getStringExtra(EXTRA_CONV_KEY) ?: return
        val genId = intent.getLongExtra(EXTRA_GENERATION_ID, -1L)
        val pr = goAsync()
        Coordinator.scheduler.execute {
            try {
                Sender.verifyAndSend(context.applicationContext, convKey, genId, chosen)
            } catch (e: Exception) {
                AppLog.error("SEND verify crashed", e)
            } finally {
                pr.finish()
            }
        }
    }
}

/** Design §8: re-resolve the live Beeper notification and verify the snapshot before firing. */
object Sender {
    fun verifyAndSend(ctx: Context, convKey: String, generationId: Long, chosen: String) {
        AppLog.line("TAP $convKey gen=$generationId chosen=$chosen")
        // 1. generation row must exist
        val gen = Store.generation(generationId)
        if (gen == null || gen.convKey != convKey) {
            AppLog.line("SEND STOP $convKey: generation $generationId not found")
            Coordinator.candidateConsumed(convKey)
            return
        }
        Store.event("tap_send", convKey)

        // 2. re-resolve current Beeper notification for this conv with a reply action
        val live = BeeperListener.instance?.let { svc ->
            (try { svc.activeNotifications } catch (e: Exception) { null } ?: emptyArray())
                .filter { it.packageName == Parsed.BEEPER_PKG }
                .mapNotNull { Parsed.parseSafe(it) }
                .filter { it.eligible && it.convKey == convKey }
                .maxByOrNull { it.sbn.postTime }
        }
        if (live == null) {
            Store.event("send_fail", convKey)
            Coordinator.candidateConsumed(convKey)
            Presenter.notice(convKey, "送信できませんでした（元の通知が見つかりません）: $chosen")
            return
        }

        // 3. newest incoming TALK (non-talk: reactions/media-only ignored) must equal the generation snapshot
        val now = live.newestIncomingTalk()
        if (now != gen.snapshot) {
            AppLog.line("SEND DISCARD $convKey: snapshot=${gen.snapshot} live=$now")
            Store.event("discarded", convKey)
            Coordinator.candidateConsumed(convKey)
            Presenter.notice(convKey, "新しいメッセージが届いたため候補を破棄しました")
            return
        }

        // 4. fire
        val err = ReplySender.send(ctx, live, chosen)
        if (err == null) {
            Store.insertSent(convKey, chosen)
            Store.event("send_ok", convKey)
            Store.insertMessage(convKey, live.selfName ?: "self", true, chosen, System.currentTimeMillis())
            Coordinator.candidateConsumed(convKey)
        } else {
            Store.event("send_fail", convKey)
            Coordinator.candidateConsumed(convKey)
            Presenter.notice(convKey, "送信に失敗しました（$err）: $chosen")
        }
        Coordinator.onChange?.invoke()
    }
}
