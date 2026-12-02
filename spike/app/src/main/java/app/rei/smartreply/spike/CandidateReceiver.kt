package app.rei.smartreply.spike

import android.app.NotificationManager
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

class CandidateReceiver : BroadcastReceiver() {
    companion object {
        const val KEY_REPLY = "ui_test_reply"
        const val EXTRA_CHOICE = "choice"
        const val EXTRA_VIA = "via"
        const val EXTRA_NOTIF_ID = "notif_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val value = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()
            ?: intent.getStringExtra(EXTRA_CHOICE)
        val via = intent.getStringExtra(EXTRA_VIA) ?: "?"
        SpikeLog.line(context, "UI-TEST-TAP: $value via=$via")
        Toast.makeText(context, "UI-TEST-TAP: $value via=$via", Toast.LENGTH_SHORT).show()
        val id = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
        if (id != -1) context.getSystemService(NotificationManager::class.java).cancel(id)
    }
}
