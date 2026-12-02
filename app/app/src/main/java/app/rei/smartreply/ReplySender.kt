package app.rei.smartreply

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** Spike ReplySender (proven on device 2026-11-18): fill the Beeper RemoteInput and fire its PendingIntent. */
object ReplySender {

    data class ReplyTarget(val actionIndex: Int, val action: Notification.Action, val input: RemoteInput)

    private fun looksLikeReply(s: CharSequence?): Boolean {
        val t = s?.toString() ?: return false
        return t.contains("返信") || t.contains("reply", ignoreCase = true)
    }

    /** Preferred: resultKey contains "reply" or action title / input label mentions 返信/Reply. Fallback: first free-form input. */
    fun pickReplyAction(actions: Array<Notification.Action>): ReplyTarget? {
        actions.forEachIndexed { i, a ->
            val inputs = a.remoteInputs ?: return@forEachIndexed
            inputs.firstOrNull { r ->
                r.resultKey.contains("reply", ignoreCase = true) || looksLikeReply(r.label)
            }?.let { return ReplyTarget(i, a, it) }
            if (looksLikeReply(a.title)) {
                (inputs.firstOrNull { it.allowFreeFormInput } ?: inputs.firstOrNull())?.let { return ReplyTarget(i, a, it) }
            }
        }
        actions.forEachIndexed { i, a ->
            a.remoteInputs?.firstOrNull { it.allowFreeFormInput }?.let { return ReplyTarget(i, a, it) }
        }
        return null
    }

    /** Returns null on success, else failure reason. */
    fun send(context: Context, p: Parsed, text: String): String? {
        val target = p.reply ?: return "返信アクションなし".also { AppLog.line("SEND FAILURE ${p.convKey}: no reply action") }
        val pi: PendingIntent = target.action.actionIntent
            ?: return "actionIntent が null".also { AppLog.line("SEND FAILURE ${p.convKey}: actionIntent null") }
        return try {
            val intent = Intent()
            val results = Bundle().apply { putCharSequence(target.input.resultKey, text) }
            RemoteInput.addResultsToIntent(target.action.remoteInputs, intent, results)
            RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            pi.send(context, 0, intent)
            AppLog.block("SEND SUCCESS ${p.convKey}", "resultKey=${target.input.resultKey} action[${target.actionIndex}]=${target.action.title} text=$text")
            null
        } catch (e: PendingIntent.CanceledException) {
            AppLog.line("SEND FAILURE ${p.convKey}: PendingIntent.CanceledException ${e.message}")
            "PendingIntent がキャンセル済み"
        } catch (e: Exception) {
            AppLog.error("SEND FAILURE ${p.convKey}", e)
            "${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
