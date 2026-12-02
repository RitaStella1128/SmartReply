package app.rei.smartreply.spike

import android.app.Notification
import android.app.Person
import android.app.RemoteInput
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.StatusBarNotification

data class Msg(
    val text: String?,
    val time: Long,
    val sender: String?,
    val personName: String?,
    val personIsBot: Boolean?,
    val hasData: Boolean,
)

data class InputInfo(
    val resultKey: String,
    val label: String?,
    val allowFreeForm: Boolean,
    val choices: List<String>,
)

data class ActionInfo(
    val index: Int,
    val title: String?,
    val semanticAction: Int,
    val hasActionIntent: Boolean,
    val inputs: List<InputInfo>,
)

/** Parsed snapshot of one Beeper notification + the live sbn (needed to fire the PendingIntent). */
data class Captured(
    val key: String,
    val sbn: StatusBarNotification,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val conversationTitle: String?,
    val isGroupFlag: Boolean?,          // android.isGroupConversation (null = extra absent)
    val template: String?,
    val selfName: String?,
    val messages: List<Msg>,
    val historic: List<Msg>,
    val actions: List<ActionInfo>,
    val reply: ReplySender.ReplyTarget?,
) {
    /** Distinct non-self senders across current messages. */
    val distinctSenders: Int
        get() = messages.mapNotNull { it.personName ?: it.sender }
            .filter { it.isNotBlank() && it != selfName }
            .toSet().size

    val officialGroup: Boolean get() = isGroupFlag == true
    val heuristicGroup: Boolean get() = !conversationTitle.isNullOrBlank() && distinctSenders >= 2
    val isGroup: Boolean get() = officialGroup || heuristicGroup

    val displayTitle: String get() = conversationTitle?.takeIf { it.isNotBlank() } ?: title ?: "(no title)"
    val latestText: String? get() = messages.lastOrNull()?.text ?: text

    companion object {
        private const val EXTRA_MESSAGES = "android.messages"
        private const val EXTRA_HISTORIC = "android.messages.historic"
        private const val EXTRA_CONV_TITLE = "android.conversationTitle"
        private const val EXTRA_IS_GROUP = "android.isGroupConversation"
        private const val EXTRA_MESSAGING_USER = "android.messagingUser"
        private const val EXTRA_SELF_NAME = "android.selfDisplayName"

        fun parse(sbn: StatusBarNotification): Captured {
            val n = sbn.notification
            val ex = n.extras ?: Bundle()
            val actions = (n.actions ?: emptyArray()).mapIndexed { i, a -> actionInfo(i, a) }
            val selfPerson = parcel<Person>(ex, EXTRA_MESSAGING_USER)
            return Captured(
                key = sbn.key,
                sbn = sbn,
                title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                bigText = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                conversationTitle = ex.getCharSequence(EXTRA_CONV_TITLE)?.toString(),
                isGroupFlag = if (ex.containsKey(EXTRA_IS_GROUP)) ex.getBoolean(EXTRA_IS_GROUP) else null,
                template = ex.getString(Notification.EXTRA_TEMPLATE),
                selfName = selfPerson?.name?.toString() ?: ex.getCharSequence(EXTRA_SELF_NAME)?.toString(),
                messages = messages(ex, EXTRA_MESSAGES),
                historic = messages(ex, EXTRA_HISTORIC),
                actions = actions,
                reply = ReplySender.pickReplyAction(n.actions ?: emptyArray()),
            )
        }

        @Suppress("DEPRECATION")
        private inline fun <reified T : Parcelable> parcel(b: Bundle, key: String): T? =
            try { b.getParcelable<Parcelable>(key) as? T } catch (e: Exception) { null }

        @Suppress("DEPRECATION")
        private fun messages(ex: Bundle, key: String): List<Msg> {
            val arr: Array<Parcelable> = try { ex.getParcelableArray(key) } catch (e: Exception) { null } ?: return emptyList()
            return arr.mapNotNull { p ->
                val b = p as? Bundle ?: return@mapNotNull null
                val person = parcel<Person>(b, "sender_person")
                Msg(
                    text = b.getCharSequence("text")?.toString(),
                    time = b.getLong("time"),
                    sender = b.getCharSequence("sender")?.toString(),
                    personName = person?.name?.toString(),
                    personIsBot = person?.isBot,
                    hasData = b.containsKey("type") && b.getString("type") != null,
                )
            }
        }

        private fun actionInfo(i: Int, a: Notification.Action) = ActionInfo(
            index = i,
            title = a.title?.toString(),
            semanticAction = a.semanticAction,
            hasActionIntent = a.actionIntent != null,
            inputs = (a.remoteInputs ?: emptyArray<RemoteInput>()).map { r ->
                InputInfo(
                    resultKey = r.resultKey,
                    label = r.label?.toString(),
                    allowFreeForm = r.allowFreeFormInput,
                    choices = (r.choices ?: emptyArray()).map { it.toString() },
                )
            },
        )
    }

    /** Human-readable dump for spike-log.txt. */
    fun dump(): String = buildString {
        val n = sbn.notification
        appendLine("pkg=${sbn.packageName} id=${sbn.id} tag=${sbn.tag} postTime=${SpikeLog.ts(sbn.postTime)} category=${n.category}")
        appendLine("template=$template")
        appendLine("title=$title")
        appendLine("text=$text")
        appendLine("bigText=$bigText")
        appendLine("conversationTitle=$conversationTitle")
        appendLine("selfName=$selfName")
        appendLine("messages[${messages.size}]:")
        messages.forEachIndexed { i, m -> appendLine("  [$i] ${fmt(m)}") }
        appendLine("historic[${historic.size}]:")
        historic.forEachIndexed { i, m -> appendLine("  [$i] ${fmt(m)}") }
        appendLine("actions[${actions.size}]:")
        actions.forEach { a ->
            appendLine("  [${a.index}] title=${a.title} semanticAction=${a.semanticAction} hasActionIntent=${a.hasActionIntent} remoteInputs=${a.inputs.size}")
            a.inputs.forEach { r ->
                appendLine("      input resultKey=${r.resultKey} label=${r.label} allowFreeFormInput=${r.allowFreeForm} choices=${r.choices}")
            }
        }
        val r = reply
        if (r != null) appendLine("REPLY-ACTION: resultKey=${r.input.resultKey}, label=${r.input.label} (action[${r.actionIndex}] title=${r.action.title})")
        else appendLine("REPLY-ACTION: NONE")
        appendLine("GROUP-SIGNAL official: android.isGroupConversation=${isGroupFlag ?: "(absent)"} -> $officialGroup")
        appendLine("GROUP-SIGNAL heuristic: conversationTitle=${if (conversationTitle.isNullOrBlank()) "absent" else "present"} distinctSenders=$distinctSenders -> $heuristicGroup")
        appendLine("GROUP-DECISION: excluded=$isGroup")
    }

    private fun fmt(m: Msg) =
        "time=${SpikeLog.ts(m.time)} sender=${m.sender} person=(name=${m.personName}, isBot=${m.personIsBot}) hasData=${m.hasData} text=${m.text}"
}
