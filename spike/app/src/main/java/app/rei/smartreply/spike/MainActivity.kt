package app.rei.smartreply.spike

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        const val TEST_TEXT = "（テスト）返信候補アプリからのテスト送信です"
        private const val CHANNEL = "spike_ui"
        private const val NOTIF_A = 1001
        private const val NOTIF_B = 1002
        private val CHOICES = arrayOf("了解です", "ありがとうございます", "あとで返信します")
    }

    private lateinit var accessText: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var logText: TextView
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(12)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        setContentView(ScrollView(this).apply { addView(root) })
        // Edge-to-edge (targetSdk 35+): keep content clear of system bars.
        root.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            v.setPadding(pad + b.left, pad + b.top, pad + b.right, pad + b.bottom)
            insets
        }

        // --- access status
        accessText = TextView(this).also { root.addView(it) }
        root.addView(button("通知アクセス設定を開く") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })

        // --- Beeper list
        root.addView(header("Beeper通知（返信可能なもの）"))
        root.addView(button("再読み込み") {
            if (!SpikeListener.refresh()) toast("リスナー未接続（通知アクセスを確認）")
            renderList()
        })
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listBox)

        // --- candidate UI test
        root.addView(header("候補UIテスト"))
        root.addView(button("A: RemoteInput選択肢つき通知を出す") { postTestA() })
        root.addView(button("B: 3つのボタンつき通知を出す") { postTestB() })

        // --- log
        root.addView(header("ログ"))
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button("ログを共有") { shareLog() })
            addView(button("ログ消去") {
                SpikeLog.clear(this@MainActivity)
                SpikeListener.store.clear()
                renderAll()
            })
            addView(button("ログ更新") { renderLog() })
        })
        logText = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 10f
            setTextIsSelectable(true)
        }
        root.addView(logText)

        createChannel()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        SpikeListener.onChange = { runOnUiThread { renderList(); renderLog() } }
        renderAll()
    }

    override fun onPause() {
        super.onPause()
        SpikeListener.onChange = null
    }

    private fun renderAll() {
        renderAccess(); renderList(); renderLog()
    }

    // ---------- access
    private fun accessGranted(): Boolean {
        val cn = ComponentName(this, SpikeListener::class.java)
        return try {
            nm.isNotificationListenerAccessGranted(cn)
        } catch (e: Exception) {
            val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
            flat.contains(packageName)
        }
    }

    private fun renderAccess() {
        val granted = accessGranted()
        val connected = SpikeListener.instance != null
        accessText.text = "通知アクセス: ${if (granted) "許可済み" else "未許可"} / リスナー接続: ${if (connected) "接続中" else "未接続"}"
    }

    // ---------- list
    private fun renderList() {
        listBox.removeAllViews()
        val items = SpikeListener.store.values.sortedByDescending { it.sbn.postTime }
        if (items.isEmpty()) {
            listBox.addView(TextView(this).apply { text = "（Beeper通知なし）" })
            return
        }
        items.forEach { c ->
            val info = TextView(this).apply {
                text = buildString {
                    append("■ ").append(c.displayTitle).append('\n')
                    append("最新: ").append(c.latestText ?: "(なし)").append('\n')
                    append("グループ: ").append(c.isGroup)
                    append(" (公式フラグ=").append(c.isGroupFlag ?: "なし")
                    append(", 推定=").append(c.heuristicGroup).append(" 送信者数=").append(c.distinctSenders).append(")\n")
                    append("返信アクション: ")
                    append(c.reply?.let { "あり (key=${it.input.resultKey})" } ?: "なし")
                }
                setPadding(0, dp(8), 0, 0)
            }
            listBox.addView(info)
            val reason = when {
                c.isGroup -> "グループのため送信不可"
                c.reply == null -> "返信アクションなしのため送信不可"
                else -> null
            }
            listBox.addView(button(reason ?: "固定文でテスト送信") {
                val err = ReplySender.send(this, c, TEST_TEXT)
                toast(if (err == null) "送信成功（PendingIntent発火）" else "送信失敗: $err")
                renderLog()
            }.apply { isEnabled = reason == null })
        }
    }

    // ---------- candidate UI test
    private fun createChannel() {
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "候補UIテスト", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun receiverIntent(via: String, notifId: Int) =
        Intent(this, CandidateReceiver::class.java)
            .putExtra(CandidateReceiver.EXTRA_VIA, via)
            .putExtra(CandidateReceiver.EXTRA_NOTIF_ID, notifId)

    private fun baseBuilder() = Notification.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_dialog_email)
        .setContentTitle("候補UIテスト")
        .setAutoCancel(true)

    private fun postTestA() {
        val input = RemoteInput.Builder(CandidateReceiver.KEY_REPLY)
            .setLabel("返信候補")
            .setChoices(CHOICES)
            .setAllowFreeFormInput(false)
            .setEditChoicesBeforeSending(RemoteInput.EDIT_CHOICES_BEFORE_SENDING_DISABLED)
            .build()
        val pi = PendingIntent.getBroadcast(
            this, 100, receiverIntent("A", NOTIF_A),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val action = Notification.Action.Builder(null, "返信候補", pi).addRemoteInput(input).build()
        nm.notify(NOTIF_A, baseBuilder().setContentText("A: RemoteInput の選択肢から選ぶ").addAction(action).build())
        SpikeLog.line(this, "UI-TEST-POST: A")
        renderLog()
    }

    private fun postTestB() {
        val b = baseBuilder().setContentText("B: ボタンから選ぶ")
        CHOICES.forEachIndexed { i, choice ->
            val pi = PendingIntent.getBroadcast(
                this, 200 + i,
                receiverIntent("B", NOTIF_B).putExtra(CandidateReceiver.EXTRA_CHOICE, choice),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            b.addAction(Notification.Action.Builder(null, choice, pi).build())
        }
        nm.notify(NOTIF_B, b.build())
        SpikeLog.line(this, "UI-TEST-POST: B")
        renderLog()
    }

    // ---------- log
    private fun renderLog() {
        logText.text = SpikeLog.tail(this, 400).ifEmpty { "（ログなし）" }
    }

    private fun shareLog() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SmartReply spike log")
            putExtra(Intent.EXTRA_TEXT, SpikeLog.readAll(this@MainActivity))
        }
        startActivity(Intent.createChooser(send, "ログを共有"))
    }

    // ---------- helpers
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun header(t: String) = TextView(this).apply {
        text = t
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(16), 0, dp(4))
    }

    private fun button(label: String, onClick: (View) -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener(onClick)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
