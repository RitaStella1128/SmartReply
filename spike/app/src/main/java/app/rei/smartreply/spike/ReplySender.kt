package app.rei.smartreply.spike

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle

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

    /** Fills the chosen RemoteInput and fires the original PendingIntent. Returns null on success, else failure reason. */
    fun send(context: Context, captured: Captured, text: String): String? {
        val target = captured.reply
        val head = "SEND key=${captured.key} title=${captured.displayTitle}"
        if (target == null) {
            SpikeLog.block(context, "$head FAILURE", "reason=no reply action")
            return "返信アクションなし"
        }
        val pi: PendingIntent? = target.action.actionIntent
        if (pi == null) {
            SpikeLog.block(context, "$head FAILURE", "reason=actionIntent null")
            return "actionIntent が null"
        }
        return try {
            val intent = Intent()
            val results = Bundle().apply { putCharSequence(target.input.resultKey, text) }
            // Pass all inputs of the action, but only the chosen key has a value.
            RemoteInput.addResultsToIntent(target.action.remoteInputs, intent, results)
            RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            pi.send(context, 0, intent)
            SpikeLog.block(
                context, "$head SUCCESS",
                "resultKey=${target.input.resultKey} action[${target.actionIndex}]=${target.action.title} creator=${pi.creatorPackage} text=$text"
            )
            null
        } catch (e: PendingIntent.CanceledException) {
            SpikeLog.block(context, "$head FAILURE", "reason=PendingIntent.CanceledException: ${e.message}")
            "PendingIntent がキャンセル済み: ${e.message}"
        } catch (e: Exception) {
            SpikeLog.block(context, "$head FAILURE", "reason=${e.javaClass.name}: ${e.message}")
            "${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
