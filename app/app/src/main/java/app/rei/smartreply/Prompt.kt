package app.rei.smartreply

/** Prompt text (Kotlin constants) + output parsing. Single source of truth for generation semantics. */
object Prompt {
    const val HISTORY_MAX_MESSAGES = 20
    const val HISTORY_MAX_CHARS = 2400
    const val STYLE_EXAMPLES = 5
    const val MAX_CANDIDATE_CHARS = 60

    const val SYSTEM_BASE =
        "あなたは本人の代わりにチャットの返信候補を作るアシスタントです。" +
            "会話履歴を読み、本人がそのまま送れる返信候補を必ず3つ、各1行で出力してください。" +
            "番号・記号・引用符・説明文は付けないでください。各候補は40字以内を目安に短くしてください。" +
            "1つ目は短い相槌や肯定、2つ目は内容に応える本命の返信、3つ目は保留や確認の返信にしてください" +
            "（内容的に不自然なら自然な別案で構いません）。" +
            "返信は、最後に届いたメッセージと同じ言語で書いてください。" +
            "履歴に書かれていない日時・場所・金額・約束を作り出してはいけません。" +
            "日程やお金に関わることは、断定せず『確認します』のような言い方にしてください。" +
            "絵文字は、相手が履歴で絵文字を使っている場合だけ使ってください。"

    /** v1.1 group addendum (Rita premise: no mentions/addressing; react to the room as Rita himself). */
    const val GROUP_ADDENDUM =
        "これはグループチャットです。特定の相手へのメンションや呼びかけ（名前を挙げて話しかける書き方）はしないでください。" +
            "誰か一人に宛てるのではなく、その場の流れへの自然な反応として、相槌・感想・短いコメントを書いてください。" +
            "直近の発言の流れに乗ってください。"

    /** v1.3: tone is set per conversation by the user (single source of tone wording). Unset/unknown => neutral. */
    const val TONE_CASUAL = "casual"
    const val TONE_NEUTRAL = "neutral"
    const val TONE_SMART = "smart"
    /** v1.4: legacy key renamed to smart (DB v5 migration + prefs rewrite). */
    const val TONE_LEGACY_POLITE = "polite"
    val TONES = listOf(TONE_CASUAL, TONE_NEUTRAL, TONE_SMART)

    /** Base voice appended for every tone (Rita's everyday chat: short, conclusion-first). */
    const val TONE_BASE = "文は短く、結論から書いてください。くどい前置き、説明口調、過剰な相槌は禁止です。"

    val TONE_PRESETS = mapOf(
        TONE_CASUAL to "親しい友人同士のチャットのような文体にしてください。タメ口で、短く自然に。堅い言い回しは禁止です。",
        TONE_NEUTRAL to "砕けすぎず堅すぎない、中間の文体にしてください。基本は普通体で、無難で自然な言い回しにしてください。",
        TONE_SMART to "丁寧な文体にしてください。文末は『です・ます』で統一し、『してます』『してる』のような縮約形は使わないでください。『いいね』のようなタメ口の相槌や感嘆は禁止です。ただし尊敬語・謙譲語を重ねた過剰な敬語や、堅すぎるビジネス文面にはしないでください。簡潔に。",
    )

    fun normTone(tone: String?): String = when (tone) {
        TONE_LEGACY_POLITE -> TONE_SMART
        in TONES -> tone!!
        else -> TONE_NEUTRAL
    }

    /** v1.7: tone instruction only; base voice moved to the style block (TONE_BASE is the blank-style fallback). */
    fun toneBlock(tone: String): String = TONE_PRESETS[normTone(tone)]!!

    val TONE_LABELS = mapOf(TONE_CASUAL to "カジュアル", TONE_NEUTRAL to "ニュートラル", TONE_SMART to "スマート")

    /** v1.7: global user style prompt (AppSettings.style_prompt). Hard cap on save. */
    const val STYLE_PROMPT_MAX = 2000
    const val TONE_PLACEHOLDER = "{tone}"

    const val DEFAULT_STYLE_PROMPT =
        "あなたは私の文体で返信候補を作ります。\n" +
            "・文は短く、結論から書く。用件だけを素直に伝える\n" +
            "・基本は普通体。砕けすぎず、堅くもしない\n" +
            "・一人称は「私」。二人称は基本的に使わない\n" +
            "・絵文字は基本使わない。使う場合も候補1つにつき1個まで\n" +
            "・「了解」「おけ」「ありがとう」「助かる」のような短い受け答えを自然に使う\n" +
            "・過剰な相槌、感嘆符の多用、ビジネス敬語、クッション言葉は使わない\n" +
            "・日程・場所・金額は履歴にある内容だけを使う。勝手に作らない"

    const val META_PROMPT =
        "あなたは文体分析の専門家です。私があなたとの会話で使ってきた文章の文体を分析し、別の返信生成AIに渡すための「文体プロンプト」を作ってください。\n" +
            "\n" +
            "出力の約束:\n" +
            "・出力は文体プロンプト本文のみ。前置き・解説・後書きは禁止\n" +
            "・全体で800字以内、プレーンテキスト\n" +
            "・生成AIへの命令形で書く（「〜してください」「〜は使わない」の形）\n" +
            "・次の観点を必ず含める: 文の長さと結論の置き方／語尾と一人称／よく使う言い回し・受け答え／絵文字の使い方／避けるべき表現\n" +
            "・分析の根拠（私の発言の引用）は含めない"

    /** Style block: user prompt with {tone} expanded; blank => pre-v1.7 base voice (TONE_BASE). */
    fun styleBlock(stylePrompt: String?, tone: String): String {
        val s = stylePrompt?.trim().orEmpty()
        if (s.isEmpty()) return TONE_BASE
        return s.replace(TONE_PLACEHOLDER, TONE_LABELS.getValue(normTone(tone)))
    }

    const val STYLE_HEADER = "本人が過去に実際に送った文の例（口調を真似てください）:"
    const val USER_TAIL = "この続きとして本人が送る返信候補を3行で出力してください。"

    /** v1.3: tone comes from the conversation setting (Store.getTone). No category-based tone wording. */
    /** v1.7 order: SYSTEM_BASE (role + hard rules) -> style block -> tone -> group -> few-shot examples. */
    fun build(tone: String, sentExamples: List<String>, group: Boolean = false, stylePrompt: String? = null): String = buildString {
        append(SYSTEM_BASE).append('\n')
        append(styleBlock(stylePrompt, tone)).append('\n')
        append(toneBlock(tone))
        if (group) append('\n').append(GROUP_ADDENDUM)
        val ex = sentExamples.take(STYLE_EXAMPLES).map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }
        if (ex.isNotEmpty()) {
            append('\n').append(STYLE_HEADER)
            ex.forEach { append("\n- ").append(it) }
        }
    }

    /** history: oldest -> newest. Keeps newest 20, then drops oldest lines until total <= 2400 chars. */
    fun user(history: List<Store.HistMsg>): String =
        render(history.takeLast(HISTORY_MAX_MESSAGES).map { (if (it.isMine) "自分: " else "相手: ") + it.body.replace('\n', ' ').trim() })

    /** Group variant: others as "<senderName>: " (context only, never echoed as addressing). Same trimming. */
    fun userGroup(history: List<Store.HistMsg>): String =
        render(history.takeLast(HISTORY_MAX_MESSAGES).map {
            val who = if (it.isMine) "自分" else it.sender?.trim()?.takeIf { s -> s.isNotEmpty() } ?: "相手"
            "$who: " + it.body.replace('\n', ' ').trim()
        })

    private fun render(rendered: List<String>): String {
        val lines = ArrayDeque(rendered)
        while (lines.size > 1 && lines.sumOf { it.length + 1 } > HISTORY_MAX_CHARS) lines.removeFirst()
        if (lines.size == 1 && lines.first().length > HISTORY_MAX_CHARS) {
            val only = lines.removeFirst()
            lines.addLast(only.take(4) + "…" + only.takeLast(HISTORY_MAX_CHARS - 5))
        }
        return lines.joinToString("\n") + "\n" + USER_TAIL
    }

    private val LEAD = Regex(
        "^(?:" +
            "[0-9０-９]+\\s*[.)．、:：）]|" +            // 1. 1) 1、
            "[(（][0-9０-９]+[)）]|" +                // (1)
            "(?:候補|案|返信)\\s*[0-9０-９]*\\s*[:：]|" +  // 候補1:
            "[-*・•●○◦▪■□►▶→>]" +                    // bullets
            ")\\s*"
    )
    private const val QUOTES = "「」『』\"“”'‘’`"

    /** Split, clean, filter (<=60 chars), dedupe, take 3. */
    fun parse(raw: String): List<String> {
        val out = LinkedHashSet<String>()
        for (l0 in raw.lines()) {
            var l = l0.trim()
            var prev: String
            do {
                prev = l
                l = LEAD.replaceFirst(l, "").trim()
                l = l.trim { it in QUOTES }.trim()
                l = l.removeSurrounding("**").trim()
            } while (l != prev)
            if (l.isEmpty() || l.length > MAX_CANDIDATE_CHARS) continue
            out += l
            if (out.size == 3) break
        }
        return out.toList()
    }

    /** Built-in sample (friend chat) for the "サンプルで生成テスト" button. */
    val SAMPLE_HISTORY = listOf(
        Store.HistMsg(false, "土曜ひま？", 1),
        Store.HistMsg(true, "いまのとこ空いてるよ", 2),
        Store.HistMsg(false, "じゃあ昼から渋谷でランチしない？ 新しい店できたんだって", 3),
    )

    /** Built-in group sample (friend) for the "グループのサンプルで生成テスト" button. */
    val SAMPLE_GROUP_HISTORY = listOf(
        Store.HistMsg(false, "週末ひま？", 1, "田中"),
        Store.HistMsg(false, "私は空いてる", 2, "佐藤"),
        Store.HistMsg(true, "俺もいける", 3),
        Store.HistMsg(false, "じゃあ3人で焼肉行こう", 4, "田中"),
    )
}
