package app.rei.smartreply

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        private const val REQ_IMPORT = 10
        private const val KEY_TAB = "tab"
        private val TONE_LABELS = Prompt.TONE_LABELS
    }

    /** Explicit palette (light/dark) so every surface/text pair is readable regardless of OEM theme. */
    private class Palette(night: Boolean) {
        val bg = if (night) 0xFF111316.toInt() else 0xFFF1F3F6.toInt()
        val card = if (night) 0xFF1C1F24.toInt() else 0xFFFFFFFF.toInt()
        val inset = if (night) 0xFF14171B.toInt() else 0xFFF5F6F8.toInt()
        val line = if (night) 0xFF2C3036.toInt() else 0xFFE1E4E8.toInt()
        val text = if (night) 0xFFE7E9EC.toInt() else 0xFF1B1D21.toInt()
        val sub = if (night) 0xFFA3A8AF.toInt() else 0xFF5F656D.toInt()
        val accent = if (night) 0xFF8AB4FF.toInt() else 0xFF2563D9.toInt()
        val onAccent = if (night) 0xFF0B1730.toInt() else 0xFFFFFFFF.toInt()
        val accentSoft = if (night) 0xFF22324D.toInt() else 0xFFE6EEFC.toInt()
        val ok = if (night) 0xFF6DD58C.toInt() else 0xFF1E8E3E.toInt()
        val warn = if (night) 0xFFF2B84B.toInt() else 0xFFB26A00.toInt()
        val danger = if (night) 0xFFF28B82.toInt() else 0xFFC5221F.toInt()
        val ripple = if (night) 0x33FFFFFF else 0x22000000
    }

    private enum class Kind { PRIMARY, SECONDARY, DANGER }

    private lateinit var c: Palette
    private lateinit var setupBox: LinearLayout
    private lateinit var modelText: TextView
    private lateinit var modelBadge: TextView
    private lateinit var progress: ProgressBar
    private lateinit var btnDownload: Button
    private lateinit var btnImport: Button
    private lateinit var btnDelete: Button
    private lateinit var btnCancelDl: Button
    private lateinit var btnSample: Button
    private lateinit var btnSampleGroup: Button
    private lateinit var sampleText: TextView
    private lateinit var convBox: LinearLayout
    private lateinit var sampleToneRow: LinearLayout
    private lateinit var statsTiles: LinearLayout
    private lateinit var statsText: TextView
    private lateinit var logText: TextView
    private lateinit var tabPages: List<ScrollView>
    private val tabItems = ArrayList<Pair<TextView, View>>()   // (pill label, attention dot)
    private var currentTab = -1
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        c = Palette(night)
        window.setBackgroundDrawable(ColorDrawable(c.bg))

        // v1.5: three persistent tab pages (created once, visibility-toggled) above a framework-view bottom bar.
        val pad = dp(16)
        val pages = FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
        val page1 = page(pages, "準備", "v${versionName()}・返信候補は端末内で生成")
        val page2 = page(pages, "会話", "新しい順・会話ごとのトーンと手動生成")
        val page3 = page(pages, "記録", "統計・ログ・データ")
        tabPages = listOf(page1, page2, page3).map { it.parent as ScrollView }
        val bar = bottomBar()
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c.bg)
            addView(pages); addView(bar)
        }
        setContentView(shell)
        shell.setOnApplyWindowInsetsListener { v, insets ->
            val (l, t, r, b) = if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                listOf(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                listOf(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            v.setPadding(l, 0, r, 0)
            tabPages.forEach { sv -> (sv.getChildAt(0)).setPadding(pad, pad + t, pad, pad) }
            bar.setPadding(0, 0, 0, b)
            insets
        }
        var root = page1

        // 1. Setup
        root.addView(card("セットアップ", "通知の読み取りと常駐に必要な許可").apply {
            setupBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            addView(setupBox)
            addView(row(
                button("通知アクセス設定") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                button("通知の許可") { requestPostNotifications() },
            ))
            addView(row(button("電池の最適化から除外") { requestBatteryExemption() }))
            addView(divider())
            addView(Switch(this@MainActivity).apply {
                text = "グループチャットでも候補を出す"
                textSize = 15f
                setTextColor(c.text)
                setPadding(0, dp(6), 0, dp(2))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                isChecked = AppSettings.groupEnabled
                setOnCheckedChangeListener { _, on ->
                    AppSettings.groupEnabled = on
                    AppLog.line("SETTING ${AppSettings.KEY_GROUP_ENABLED}=$on")
                }
            })
        })

        // 2. Model
        root.addView(card("モデル", "Gemma 4 E2B（端末内で動作）").apply {
            val head = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            modelText = text("", 14f, c.text).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            modelBadge = badge("")
            head.addView(modelText); head.addView(modelBadge)
            addView(head)
            progress = ProgressBar(this@MainActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progressTintList = ColorStateList.valueOf(c.accent)
                setPadding(0, dp(8), 0, 0)
            }
            addView(progress)
            btnDownload = button("ダウンロード（${ModelManager.MODEL_SIZE_LABEL}・Wi-Fi推奨）", Kind.PRIMARY) { confirmDownload() }
            btnImport = button("ファイルから取り込む") { pickModelFile() }
            btnCancelDl = button("中止") { ModelManager.cancelDownload() }
            btnDelete = button("削除", Kind.DANGER) {
                confirm("モデルファイルを削除しますか？") { Coordinator.deleteModel() }
            }
            addView(row(btnDownload))
            addView(row(btnImport, btnCancelDl, btnDelete, weights = floatArrayOf(2f, 1f, 1f)))
        })

        // 3. Sample test
        root.addView(card("生成テスト", "内蔵の会話例で候補を作って確認").apply {
            addView(label("サンプル生成のトーン"))
            sampleToneRow = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
            addView(sampleToneRow)
            btnSample = button("1対1で生成テスト", Kind.PRIMARY) { runSample() }
            btnSampleGroup = button("グループで生成テスト", Kind.PRIMARY) { runSample(group = true) }
            addView(row(btnSample, btnSampleGroup))
            sampleText = text("", 14f, c.text).apply {
                setTextIsSelectable(true)
                background = rounded(c.inset, dp(10).toFloat())
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setLineSpacing(0f, 1.15f)
                visibility = View.GONE
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            }
            addView(sampleText)
        })

        // 3b. Style prompt (v1.7) — global, applies to every conversation; tone stays per conversation.
        root.addView(card("文体プロンプト", "候補の文体を決めるプロンプト。全会話共通。会話ごとのトーンと併用され、{tone} は現在のトーン名に置き換わります。").apply {
            val count = text("", 12f, c.sub).apply { setPadding(0, dp(4), 0, 0) }
            val edit = EditText(this@MainActivity).apply {
                setText(AppSettings.stylePrompt)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                isSingleLine = false
                minLines = 6; maxLines = 14
                gravity = Gravity.TOP or Gravity.START
                textSize = 14f
                setTextColor(c.text)
                setHintTextColor(c.sub)
                hint = "空欄なら内蔵の基本文体を使います"
                background = rounded(c.inset, dp(10).toFloat(), c.line)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setLineSpacing(0f, 1.15f)
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
            fun updateCount() {
                val n = edit.text.length
                count.text = "${n}字・目安 300〜800字（上限 ${Prompt.STYLE_PROMPT_MAX}字）"
                count.setTextColor(if (n > Prompt.STYLE_PROMPT_MAX) c.danger else c.sub)
            }
            edit.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(s: Editable?) { updateCount() }
            })
            updateCount()
            addView(edit); addView(count)
            val status = text("", 12f, c.ok).apply { setPadding(0, dp(6), 0, 0); visibility = View.GONE }
            fun flash(msg: String, color: Int = c.ok) {
                status.text = msg; status.setTextColor(color); status.visibility = View.VISIBLE
            }
            addView(row(
                button("保存", Kind.PRIMARY) {
                    val raw = edit.text.toString()
                    AppSettings.stylePrompt = raw
                    val saved = AppSettings.stylePrompt
                    if (saved != raw) edit.setText(saved)
                    AppLog.line("SETTING style_prompt len=${saved.length}")
                    flash(if (saved.length < raw.length) "保存しました（${Prompt.STYLE_PROMPT_MAX}字で切り詰め）" else "保存しました（${saved.length}字）")
                },
                button("推奨に戻す（要保存）") {
                    edit.setText(Prompt.DEFAULT_STYLE_PROMPT)
                    flash("推奨プロンプトを入れました。保存で反映されます", c.warn)
                },
            ))
            addView(status)
            addView(divider())
            addView(label("メタプロンプト：普段使っているAIに貼ると、あなたの文体プロンプトを作ってくれます。出力をこの欄に貼って保存してください。"))
            val metaBody = text(Prompt.META_PROMPT, 13f, c.text).apply {
                setTextIsSelectable(true)
                background = rounded(c.inset, dp(10).toFloat())
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setLineSpacing(0f, 1.15f)
                visibility = View.GONE
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            }
            val metaChevron = text("▸", 15f, c.sub)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                isClickable = true
                contentDescription = "メタプロンプトを開閉"
                addView(text("メタプロンプトを表示", 14f, c.text).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
                addView(metaChevron)
                setOnClickListener {
                    val open = metaBody.visibility != View.VISIBLE
                    metaBody.visibility = if (open) View.VISIBLE else View.GONE
                    metaChevron.text = if (open) "▾" else "▸"
                }
            })
            addView(metaBody)
            addView(row(button("メタプロンプトをコピー") {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("メタプロンプト", Prompt.META_PROMPT))
                AppLog.line("META-PROMPT COPIED")
                Toast.makeText(this@MainActivity, "メタプロンプトをコピーしました", Toast.LENGTH_SHORT).show()
            }))
        })

        // 4. Conversations (tone + generate-now per conversation) — tab 2
        root = page2
        root.addView(card("会話", "会話ごとのトーン（未設定はニュートラル）と手動生成").apply {
            convBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            addView(convBox)
        })

        // 5. Stats — tab 3
        root = page3
        root.addView(card("統計", null).apply {
            statsTiles = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
            addView(statsTiles)
            statsText = text("", 13f, c.sub).apply { setPadding(0, dp(10), 0, 0); setLineSpacing(0f, 1.2f) }
            addView(statsText)
        })

        // 6. Data & log
        root.addView(card("データとログ", null).apply {
            // v1.4: log accordion, collapsed by default.
            val logBody = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            val logHeaderLabel = text("ログ", 15f, c.text, bold = true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            val logChevron = text("▸", 15f, c.sub)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
                isClickable = true
                contentDescription = "ログを開閉"
                addView(logHeaderLabel); addView(logChevron)
                setOnClickListener {
                    val open = logBody.visibility != View.VISIBLE
                    logBody.visibility = if (open) View.VISIBLE else View.GONE
                    logChevron.text = if (open) "▾" else "▸"
                    if (open) renderLog()
                }
            })
            logBody.addView(row(
                button("ログを共有") { shareLog() },
                button("ログ消去") { AppLog.clear(); renderLog() },
                button("ログ更新") { renderLog() },
            ))
            logText = TextView(this@MainActivity).apply {
                typeface = Typeface.MONOSPACE; textSize = 10f; setTextIsSelectable(true)
                setTextColor(c.text)
                setLineSpacing(0f, 1.1f)
                background = rounded(c.inset, dp(10).toFloat())
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            }
            logBody.addView(logText)
            addView(logBody)
            addView(divider())
            addView(row(button("全データを削除", Kind.DANGER) {
                confirm("会話履歴・候補・送信ログ・統計をすべて削除します。よろしいですか？") { Coordinator.clearAll() }
            }))
        })

        // Initial tab: 会話, unless the model file is not present yet (first run) → 準備. Rotation keeps the current tab.
        val initial = savedInstanceState?.getInt(KEY_TAB, -1)?.takeIf { it in 0..2 }
            ?: if (ModelManager.modelFile().exists()) 1 else 0
        selectTab(initial)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, currentTab)
    }

    override fun onResume() {
        super.onResume()
        ModelManager.listener = { runOnUiThread { renderModel() } }
        Coordinator.onChange = { runOnUiThread { renderData() } }
        renderAll()   // includes per-conversation tone rows via renderData()
        renderSampleTone()
    }

    override fun onPause() {
        super.onPause()
        ModelManager.listener = null
        Coordinator.onChange = null
    }

    private fun renderAll() { renderSetup(); renderModel(); renderData() }

    private fun renderData() { renderSetup(); renderConversations(); renderStats(); renderLog() }

    // ---------- 1. setup
    private fun accessGranted(): Boolean = try {
        nm.isNotificationListenerAccessGranted(ComponentName(this, BeeperListener::class.java))
    } catch (e: Exception) {
        (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "").contains(packageName)
    }

    private fun postGranted() = Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun batteryExempt() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun renderSetup() {
        setupBox.removeAllViews()
        val access = accessGranted()
        val listener = BeeperListener.instance != null
        setupBox.addView(statusRow("通知アクセス", access, if (access) "許可済み" else "未許可"))
        setupBox.addView(statusRow("リスナー", listener, if (listener) "接続中" else "未接続"))
        setupBox.addView(statusRow("通知の表示", postGranted(), if (postGranted()) "許可済み" else "未許可"))
        val be = batteryExempt()
        setupBox.addView(statusRow("電池の最適化", be, if (be) "除外済み" else "未除外"))
        if (!be) setupBox.addView(text("候補生成が止まる場合があります", 12f, c.warn).apply { setPadding(dp(18), 0, 0, dp(2)) })
        updateSetupDot()
    }

    private fun requestPostNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !postGranted()) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        else toast("許可済みです")
    }

    @Suppress("BatteryLife")
    private fun requestBatteryExemption() {
        if (batteryExempt()) { toast("除外済みです"); return }
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        renderSetup()
    }

    // ---------- 2. model
    private fun renderModel() {
        val s = ModelManager.state
        val (state, tone) = when (s) {
            is ModelManager.State.None -> "未取得" to c.warn
            is ModelManager.State.Downloading -> "取得中 ${s.pct}%（${s.label}）" to c.accent
            is ModelManager.State.Ready -> "取得済み（未ロード）" to c.ok
            is ModelManager.State.Loading -> "ロード中…" to c.accent
            is ModelManager.State.Loaded -> "ロード済み（${s.backend}）" to c.ok
            is ModelManager.State.Error -> "エラー: ${s.msg}" to c.danger
        }
        modelText.text = buildString {
            append("状態: ").append(state)
            if (ModelManager.modelFile().exists()) append("\nファイル: ${ModelManager.modelFile().length() / (1024 * 1024)}MB")
        }
        modelBadge.text = when (s) {
            is ModelManager.State.None -> "未取得"
            is ModelManager.State.Downloading -> "取得中"
            is ModelManager.State.Ready -> "準備OK"
            is ModelManager.State.Loading -> "ロード中"
            is ModelManager.State.Loaded -> "稼働中"
            is ModelManager.State.Error -> "エラー"
        }
        styleBadge(modelBadge, tone)
        val dl = s is ModelManager.State.Downloading
        progress.visibility = if (dl) View.VISIBLE else View.GONE
        if (dl) progress.progress = (s as ModelManager.State.Downloading).pct
        val present = ModelManager.modelFile().exists()
        btnDownload.isEnabled = !dl && !present
        btnImport.isEnabled = !dl && !present
        btnCancelDl.isEnabled = dl
        btnDelete.isEnabled = !dl && present
        btnSample.isEnabled = ModelManager.isAvailable() && s !is ModelManager.State.Loading
        btnSampleGroup.isEnabled = btnSample.isEnabled
        updateSetupDot()
    }

    private fun confirmDownload() = confirm(
        "モデル（${ModelManager.MODEL_SIZE_LABEL}）をダウンロードします。Wi-Fi接続を推奨します。続けますか？"
    ) { ModelManager.download() }

    private fun pickModelFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        startActivityForResult(i, REQ_IMPORT)
    }

    @Deprecated("framework Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT && resultCode == RESULT_OK) data?.data?.let { ModelManager.import(it) }
    }

    private fun runSample(group: Boolean = false) {
        btnSample.isEnabled = false
        btnSampleGroup.isEnabled = false
        sampleText.visibility = View.VISIBLE
        sampleText.text = "生成中…（初回はモデルのロードに時間がかかります）"
        Coordinator.sampleTest(group, AppSettings.sampleTone, AppSettings.stylePrompt) { cands, info ->
            runOnUiThread {
                sampleText.text = if (cands == null) info
                else (if (group) "[グループ] " else "") + "($info)\n" + cands.mapIndexed { i, c -> "${i + 1}. $c" }.joinToString("\n").ifEmpty { "（有効な候補なし）" }
                renderModel(); renderLog()
            }
        }
    }

    // ---------- tone
    /** Segmented 3-way tone selector; the current segment is filled + disabled (not re-clickable). */
    private fun toneButtons(current: String, onPick: (String) -> Unit): List<Button> = Prompt.TONES.mapIndexed { i, t ->
        val sel = t == current
        val r = dp(10).toFloat()
        val radii = when (i) {
            0 -> floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            Prompt.TONES.size - 1 -> floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            else -> FloatArray(8)
        }
        Button(this).apply {
            text = TONE_LABELS.getValue(t)
            isAllCaps = false
            textSize = 13f
            stateListAnimator = null
            minHeight = dp(40); minimumHeight = dp(40); minWidth = 0; minimumWidth = 0
            setPadding(dp(4), 0, dp(4), 0)
            setTypeface(null, if (sel) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (sel) c.onAccent else c.text)
            val shape = GradientDrawable().apply {
                cornerRadii = radii
                setColor(if (sel) c.accent else c.card)
                setStroke(dp(1), if (sel) c.accent else c.line)
            }
            background = RippleDrawable(ColorStateList.valueOf(c.ripple), shape, null)
            isEnabled = !sel
            setOnClickListener { onPick(t) }
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { if (i > 0) marginStart = -dp(1) }
        }
    }

    private fun renderSampleTone() {
        sampleToneRow.removeAllViews()
        toneButtons(AppSettings.sampleTone) { t ->
            AppSettings.sampleTone = t
            AppLog.line("SETTING ${AppSettings.KEY_SAMPLE_TONE}=$t")
            renderSampleTone()
        }.forEach { sampleToneRow.addView(it) }
    }

    // ---------- conversations (tone rows + generate-now), rebuilt on resume/change
    private fun renderConversations() {
        convBox.removeAllViews()
        val tones = Store.listConversationsForUi().associate { it.convKey to it.tone }
        val rows = Store.conversations()
        if (rows.isEmpty()) {
            convBox.addView(text("まだ会話がありません。Beeperでメッセージを受信すると表示されます（グループはスイッチがONのときのみ）。", 13f, c.sub))
            return
        }
        rows.forEachIndexed { idx, r ->
            if (idx > 0) convBox.addView(divider())
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, 0) }
            head.addView(text(r.title, 15f, c.text, bold = true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            head.addView(badge(if (r.isGroup) "グループ" else "個人").also { styleBadge(it, if (r.isGroup) c.accent else c.sub) })
            head.addView(text("${r.messageCount}件", 12f, c.sub).apply { setPadding(dp(8), 0, 0, 0) })
            convBox.addView(head)
            convBox.addView(text(
                "最新の候補: " + if (r.lastCandidates.isEmpty()) "なし" else r.lastCandidates.joinToString(" / "),
                13f, c.sub,
            ).apply { setPadding(0, dp(4), 0, dp(8)) })

            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun fill(current: String) {
                btnRow.removeAllViews()
                toneButtons(current) { t ->
                    Store.setTone(r.convKey, t)
                    AppLog.line("TONE conv=${r.convKey} tone=$t")
                    fill(Store.getTone(r.convKey))
                }.forEach { btnRow.addView(it) }
            }
            fill(tones[r.convKey] ?: Store.getTone(r.convKey))
            convBox.addView(btnRow)

            convBox.addView(row(button("今すぐ候補生成") {
                if (!ModelManager.isAvailable()) { toast("モデルが未準備です"); return@button }
                if (Store.newestIncoming(r.convKey) == null) { toast("相手からのメッセージがまだありません"); return@button }
                toast("生成を開始しました（完了すると通知が出ます）")
                Coordinator.generateNow(r.convKey)
            }))
        }
    }

    // ---------- stats
    private fun renderStats() {
        val cnt = Store.eventCounts()
        val shown = cnt["shown"] ?: 0
        val tap = cnt["tap_send"] ?: 0
        val ok = cnt["send_ok"] ?: 0
        fun pct(a: Int, b: Int) = if (b == 0) "-" else "${a * 100 / b}%"
        statsTiles.removeAllViews()
        listOf("候補表示" to shown, "タップ" to tap, "送信成功" to ok).forEachIndexed { i, (k, v) ->
            statsTiles.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = rounded(c.inset, dp(10).toFloat())
                setPadding(dp(6), dp(10), dp(6), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8) }
                addView(text(v.toString(), 22f, c.text, bold = true).apply { gravity = Gravity.CENTER })
                addView(text(k, 12f, c.sub).apply { gravity = Gravity.CENTER })
            })
        }
        statsText.text = buildString {
            append("採用率（タップ÷表示）: ").append(pct(tap, shown)).append('\n')
            append("送信成功率（成功÷タップ）: ").append(pct(ok, tap)).append('\n')
            append("破棄: ").append(cnt["discarded"] ?: 0).append(" / 送信失敗: ").append(cnt["send_fail"] ?: 0)
        }
    }

    // ---------- log
    private fun renderLog() { logText.text = AppLog.tail(300).ifEmpty { "（ログなし）" } }

    private fun shareLog() {
        val all = AppLog.readAll()
        val body = if (all.length > 300_000) all.takeLast(300_000) else all
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SmartReply log")
            putExtra(Intent.EXTRA_TEXT, body)
        }
        startActivity(Intent.createChooser(send, "ログを共有"))
    }

    // ---------- tabs (v1.5)
    /** One tab page: its own ScrollView (kept alive for the activity's lifetime) with a page header. Returns the content column. */
    private fun page(host: FrameLayout, title: String, caption: String): LinearLayout {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(title, 24f, c.text, bold = true).apply { setPadding(dp(4), dp(4), 0, 0) })
        col.addView(text(caption, 13f, c.sub).apply { setPadding(dp(4), 0, 0, dp(12)) })
        host.addView(ScrollView(this).apply {
            setBackgroundColor(c.bg)
            isFillViewport = true
            visibility = View.INVISIBLE
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            addView(col)
        })
        return col
    }

    private fun bottomBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c.card)
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        bar.addView(View(this).apply { setBackgroundColor(c.line); layoutParams = LinearLayout.LayoutParams(-1, dp(1)) })
        val items = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(8), dp(8), dp(10))
        }
        listOf("準備", "会話", "記録").forEachIndexed { i, name ->
            val pill = text(name, 14f, c.sub).apply {
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(6), dp(20), dp(6))
                minWidth = dp(72)
            }
            val dot = View(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c.warn) }
                layoutParams = FrameLayout.LayoutParams(dp(8), dp(8), Gravity.TOP or Gravity.END).apply { topMargin = dp(2); marginEnd = dp(2) }
                visibility = View.GONE
            }
            val holder = FrameLayout(this).apply {
                addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                addView(dot)
            }
            items.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                isClickable = true
                contentDescription = "${name}タブ"
                background = RippleDrawable(ColorStateList.valueOf(c.ripple), null, rounded(Color.WHITE, dp(14).toFloat()))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                addView(holder, LinearLayout.LayoutParams(-2, -2))
                setOnClickListener { selectTab(i) }
            })
            tabItems.add(pill to dot)
        }
        bar.addView(items)
        return bar
    }

    /** Pure visibility toggle: pages are never rebuilt, so each keeps its scroll position and live state. */
    private fun selectTab(i: Int) {
        if (i == currentTab) return
        currentTab = i
        tabPages.forEachIndexed { k, sv -> sv.visibility = if (k == i) View.VISIBLE else View.INVISIBLE }
        tabItems.forEachIndexed { k, (pill, _) ->
            val on = k == i
            pill.setTextColor(if (on) c.accent else c.sub)
            pill.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            pill.background = if (on) rounded(c.accentSoft, dp(14).toFloat()) else null
            pill.isSelected = on
        }
    }

    /** Attention dot on the 準備 tab while setup or model still needs action (visible from any tab). */
    private fun updateSetupDot() {
        if (tabItems.isEmpty()) return
        val needs = !accessGranted() || BeeperListener.instance == null || !postGranted() || !ModelManager.modelFile().exists()
        tabItems[0].second.visibility = if (needs) View.VISIBLE else View.GONE
    }

    // ---------- view helpers
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) { "" }

    private fun rounded(color: Int, radius: Float, stroke: Int? = null) = GradientDrawable().apply {
        cornerRadius = radius; setColor(color); if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun label(t: String) = text(t, 13f, c.sub).apply { setPadding(0, 0, 0, dp(6)) }

    private fun card(title: String, caption: String?) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(c.card, dp(16).toFloat(), c.line)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        addView(text(title, 17f, c.text, bold = true).apply { if (caption == null) setPadding(0, 0, 0, dp(8)) })
        if (caption != null) addView(text(caption, 12f, c.sub).apply { setPadding(0, dp(2), 0, dp(10)) })
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(c.line)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(10); bottomMargin = dp(8) }
    }

    private fun badge(t: String) = TextView(this).apply {
        text = t; textSize = 11f; setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(8), dp(2), dp(8), dp(2))
    }

    private fun styleBadge(v: TextView, color: Int) {
        v.setTextColor(color)
        v.background = rounded((color and 0x00FFFFFF) or 0x26000000, dp(10).toFloat())
    }

    private fun statusRow(name: String, good: Boolean, value: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(3), 0, dp(3))
        addView(View(this@MainActivity).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (good) c.ok else c.warn) }
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(10) }
        })
        addView(text(name, 14f, c.text).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        addView(text(value, 14f, if (good) c.ok else c.warn, bold = true))
    }

    private fun button(label: String, kind: Kind = Kind.SECONDARY, onClick: (View) -> Unit): Button =
        object : Button(this) {
            override fun setEnabled(enabled: Boolean) { super.setEnabled(enabled); alpha = if (enabled) 1f else 0.38f }
        }.apply {
            text = label; isAllCaps = false; textSize = 14f
            stateListAnimator = null
            minHeight = dp(44); minimumHeight = dp(44)
            setPadding(dp(10), 0, dp(10), 0)
            val r = dp(10).toFloat()
            val shape = when (kind) {
                Kind.PRIMARY -> rounded(c.accent, r)
                Kind.SECONDARY -> rounded(c.accentSoft, r)
                Kind.DANGER -> rounded(c.card, r, c.danger)
            }
            setTextColor(when (kind) { Kind.PRIMARY -> c.onAccent; Kind.SECONDARY -> c.accent; Kind.DANGER -> c.danger })
            if (kind == Kind.PRIMARY) setTypeface(typeface, Typeface.BOLD)
            background = RippleDrawable(ColorStateList.valueOf(c.ripple), shape, null)
            setOnClickListener(onClick)
        }

    /** Buttons share the row width equally (or by [weights]) with a small gap. */
    private fun row(vararg views: View, weights: FloatArray? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        views.forEachIndexed { i, v ->
            v.layoutParams = LinearLayout.LayoutParams(0, -2, weights?.get(i) ?: 1f).apply { if (i > 0) marginStart = dp(8) }
            addView(v)
        }
    }

    private fun confirm(msg: String, onOk: () -> Unit) {
        AlertDialog.Builder(this).setMessage(msg)
            .setPositiveButton("OK") { _, _ -> onOk() }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
