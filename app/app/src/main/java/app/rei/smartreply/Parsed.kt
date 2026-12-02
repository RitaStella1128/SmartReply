package app.rei.smartreply

import android.app.Notification
import android.app.Person
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.StatusBarNotification

/**
 * One MessagingStyle message. sender==null means the device user (platform convention).
 * hasMedia (v1.6): Message dataUri != null OR dataMimeType != null.
 */
data class Msg(val text: String?, val time: Long, val sender: String?, val hasMedia: Boolean = false) {
    /** v1.6: non-talk = reaction OR media-only (stored in messages.is_reaction). */
    val nonTalk: Boolean get() = ReactionClassifier.isReaction(text) || MediaClassifier.isMediaOnly(this)
}

/** Newest incoming message; used as generation snapshot and send-time verification key. */
data class Snapshot(val time: Long, val body: String)

/**
 * Parsed Beeper notification (spike Captured logic, trimmed to what the MVP needs).
 * Group detection = official isGroupConversation OR (conversationTitle present AND >=2 distinct non-self senders).
 */
class Parsed(
    val sbn: StatusBarNotification,
    val title: String?,
    val conversationTitle: String?,
    val isGroupFlag: Boolean?,
    val template: String?,
    val selfName: String?,
    val messages: List<Msg>,
    val historic: List<Msg>,
    val reply: ReplySender.ReplyTarget?,
) {
    fun isMine(m: Msg): Boolean = m.sender == null || (selfName != null && m.sender == selfName)

    val distinctSenders: Int
        get() = messages.filter { !isMine(it) }.mapNotNull { it.sender?.takeIf { s -> s.isNotBlank() } }.toSet().size

    val officialGroup: Boolean get() = isGroupFlag == true
    val heuristicGroup: Boolean get() = !conversationTitle.isNullOrBlank() && distinctSenders >= 2
    val isGroup: Boolean get() = officialGroup || heuristicGroup

    val isMessagingStyle: Boolean get() = template == MESSAGING_TEMPLATE

    val displayTitle: String? get() = conversationTitle?.takeIf { it.isNotBlank() } ?: title?.takeIf { it.isNotBlank() }

    /** 1:1: "conv:" + partner name. Group (v1.1): "grp:" + (conversationTitle else title). */
    val convKey: String? get() = displayTitle?.let { if (isGroup) "grp:$it" else "conv:$it" }

    /** Group skipped only because the "group_enabled" setting is OFF. */
    val groupDisabled: Boolean get() = isGroup && !AppSettings.groupEnabled

    /** Ingest/generate target: Beeper + MessagingStyle + reply action + (not group OR group_enabled) + has title. */
    val eligible: Boolean
        get() = sbn.packageName == BEEPER_PKG && isMessagingStyle && reply != null && !groupDisabled && convKey != null

    /** EXTRA_MESSAGES + EXTRA_HISTORIC_MESSAGES, in time order: messages with text, plus (v1.6) media messages with blank text. */
    val allMessages: List<Msg>
        get() = (historic + messages).filter { !it.text.isNullOrBlank() || it.hasMedia }.sortedBy { it.time }

    fun newestIncoming(): Snapshot? =
        allMessages.lastOrNull { !isMine(it) }?.let { Snapshot(it.time, it.text ?: "") }

    /** v1.2/v1.6: newest incoming message that is talk (not reaction, not media-only) — snapshot / send verification key. */
    fun newestIncomingTalk(): Snapshot? =
        allMessages.lastOrNull { !isMine(it) && !it.nonTalk }?.let { Snapshot(it.time, it.text ?: "") }

    fun newestIsMine(): Boolean = allMessages.lastOrNull()?.let { isMine(it) } ?: false

    fun reason(): String = when {
        sbn.packageName != BEEPER_PKG -> "not-beeper"
        !isMessagingStyle -> "template=$template"
        reply == null -> "no-reply-action"
        groupDisabled -> "group_disabled official=$officialGroup heuristic=$heuristicGroup title=\"$title\" conversationTitle=\"$conversationTitle\""
        convKey == null -> "no-title"
        else -> "eligible"
    }

    companion object {
        const val BEEPER_PKG = "com.beeper.android"
        const val MESSAGING_TEMPLATE = "android.app.Notification\$MessagingStyle"
        private const val EXTRA_MESSAGES = "android.messages"
        private const val EXTRA_HISTORIC = "android.messages.historic"
        private const val EXTRA_CONV_TITLE = "android.conversationTitle"
        private const val EXTRA_IS_GROUP = "android.isGroupConversation"
        private const val EXTRA_MESSAGING_USER = "android.messagingUser"
        private const val EXTRA_SELF_NAME = "android.selfDisplayName"

        fun parseSafe(sbn: StatusBarNotification): Parsed? = try {
            parse(sbn)
        } catch (e: Exception) {
            AppLog.error("PARSE-ERROR key=${sbn.key}", e)
            null
        }

        fun parse(sbn: StatusBarNotification): Parsed {
            val n = sbn.notification
            val ex = n.extras ?: Bundle()
            val selfPerson = parcel<Person>(ex, EXTRA_MESSAGING_USER)
            return Parsed(
                sbn = sbn,
                title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                conversationTitle = ex.getCharSequence(EXTRA_CONV_TITLE)?.toString(),
                isGroupFlag = if (ex.containsKey(EXTRA_IS_GROUP)) ex.getBoolean(EXTRA_IS_GROUP) else null,
                template = ex.getString(Notification.EXTRA_TEMPLATE),
                selfName = selfPerson?.name?.toString() ?: ex.getCharSequence(EXTRA_SELF_NAME)?.toString(),
                messages = messages(ex, EXTRA_MESSAGES),
                historic = messages(ex, EXTRA_HISTORIC),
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
                    sender = person?.name?.toString() ?: b.getCharSequence("sender")?.toString(),
                    // MessagingStyle.Message KEY_DATA_URI="uri", KEY_DATA_MIME_TYPE="type".
                    hasMedia = parcel<Parcelable>(b, "uri") != null || b.getString("type") != null,
                )
            }
        }
    }
}
