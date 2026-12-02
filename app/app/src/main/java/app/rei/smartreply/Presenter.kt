package app.rei.smartreply

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/** Candidate notification (D5 方式A: RemoteInput.setChoices chips) + notices. */
object Presenter {
    const val CH_CANDIDATES = "candidates"
    const val CH_NOTICES = "notices"
    const val KEY_CHOICE = "sr_choice"

    private lateinit var app: Context
    private val nm: NotificationManager get() = app.getSystemService(NotificationManager::class.java)

    fun init(ctx: Context) {
        app = ctx.applicationContext
        nm.createNotificationChannel(
            NotificationChannel(CH_CANDIDATES, "返信候補", NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null); enableVibration(false)
            }
        )
        nm.createNotificationChannel(NotificationChannel(CH_NOTICES, "お知らせ", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun candidateId(convKey: String) = convKey.hashCode()
    private fun noticeId(convKey: String?) = ("notice:" + (convKey ?: "")).hashCode()

    private fun canPost(): Boolean =
        app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        app, 0, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun show(convKey: String, title: String, generationId: Long, latestIncoming: String, candidates: List<String>): Boolean {
        if (!canPost()) { AppLog.line("PRESENT SKIP: POST_NOTIFICATIONS not granted"); return false }
        val input = RemoteInput.Builder(KEY_CHOICE)
            .setLabel("返信候補")
            .setChoices(candidates.toTypedArray<CharSequence>())
            .setAllowFreeFormInput(false)
            .setEditChoicesBeforeSending(RemoteInput.EDIT_CHOICES_BEFORE_SENDING_DISABLED)
            .build()
        val intent = Intent(app, SendReceiver::class.java)
            .putExtra(SendReceiver.EXTRA_CONV_KEY, convKey)
            .putExtra(SendReceiver.EXTRA_GENERATION_ID, generationId)
        val pi = PendingIntent.getBroadcast(
            app, generationId.toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        val action = Notification.Action.Builder(null, "返信候補", pi).addRemoteInput(input).build()
        val body = if (latestIncoming.length > 80) latestIncoming.take(80) + "…" else latestIncoming
        val n = Notification.Builder(app, CH_CANDIDATES)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openApp())
            .setOnlyAlertOnce(true)
            .addAction(action)
            .build()
        nm.notify(candidateId(convKey), n)
        return true
    }

    fun cancelCandidate(convKey: String) = nm.cancel(candidateId(convKey))

    fun notice(convKey: String?, text: String) {
        AppLog.line("NOTICE ${convKey ?: "-"}: $text")
        if (!canPost()) return
        val n = Notification.Builder(app, CH_NOTICES)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("SmartReply")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        nm.notify(noticeId(convKey), n)
    }

    fun cancelAll() = nm.cancelAll()
}
