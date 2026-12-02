# TASK: SmartReply v1.7 — user-editable style prompt + recommended default + copyable meta-prompt (Rita, 2026-12-02)

## Concept
- A global free-text "style prompt" steers candidate wording. Stored in SharedPreferences (AppSettings), key style_prompt.
- Per-conversation tone (casual/neutral/smart) stays as a separate layer — do not break it.
- Prompt composition order in Prompt.build: [existing role + hard rules] -> [style block: user style prompt] -> [tone instruction] -> [group instruction if group] -> [few-shot examples]. Existing hard rules (3 candidates, no inventing facts/dates) stay intact and BEFORE the style block.
- Placeholder: in the style prompt, the literal "{tone}" expands to the current tone label (カジュアル/ニュートラル/スマート) at build time. No other placeholders.
- If the stored style prompt is blank, fall back to the built-in base-voice line used before this change (generation must never lack style guidance).
- Length: hard cap 2000 chars on save (truncate + log). UI shows live char count with guidance text 「目安 300〜800字」.

## Recommended default prompt (initial value, ship verbatim as DEFAULT_STYLE_PROMPT)
あなたは私の文体で返信候補を作ります。
・文は短く、結論から書く。用件だけを素直に伝える
・基本は普通体。砕けすぎず、堅くもしない
・一人称は「私」。二人称は基本的に使わない
・絵文字は基本使わない。使う場合も候補1つにつき1個まで
・「了解」「おけ」「ありがとう」「助かる」のような短い受け答えを自然に使う
・過剰な相槌、感嘆符の多用、ビジネス敬語、クッション言葉は使わない
・日程・場所・金額は履歴にある内容だけを使う。勝手に作らない

## Meta-prompt (ship verbatim as META_PROMPT; shown in UI, copyable)
あなたは文体分析の専門家です。私があなたとの会話で使ってきた文章の文体を分析し、別の返信生成AIに渡すための「文体プロンプト」を作ってください。

出力の約束:
・出力は文体プロンプト本文のみ。前置き・解説・後書きは禁止
・全体で800字以内、プレーンテキスト
・生成AIへの命令形で書く（「〜してください」「〜は使わない」の形）
・次の観点を必ず含める: 文の長さと結論の置き方／語尾と一人称／よく使う言い回し・受け答え／絵文字の使い方／避けるべき表現
・分析の根拠（私の発言の引用）は含めない

## UI (準備 tab, new card 「文体プロンプト」 — place it after the 生成テスト card)
- Caption: 候補の文体を決めるプロンプト。全会話共通。
- Multi-line EditText prefilled with the current style prompt (default = recommended on first run).
- Char count + guidance line.
- Buttons: 保存 (saves; AppLog "SETTING style_prompt len=<n>"; toast or inline confirmation) / 推奨に戻す (restores DEFAULT_STYLE_PROMPT into the field; user still presses 保存 to apply — state this in the caption or button label 推奨に戻す) / メタプロンプトをコピー (copies META_PROMPT to clipboard; AppLog "META-PROMPT COPIED"; brief UI feedback).
- Meta-prompt preview: a collapsible text (tap to show/hide, default hidden) so the user can read before copying.

## Generation wiring
- Coordinator passes AppSettings.stylePrompt into Prompt.build for BOTH auto generation and the manual generate-now; sample tests in MainActivity also use it (with sample tone).
- GEN and SAMPLE log lines gain styleLen=<effective style prompt length after fallback/expansion not needed — raw stored length; 0 if fallback>.

## Version
versionCode 10, versionName "1.7-style". DB unchanged. Pinned signing unchanged. README: v1.7 section (Japanese): feature, composition with tone, recommended prompt summary, meta-prompt usage steps (1. コピー 2. 普段のAIに貼る 3. 出力を文体欄に貼って保存).

## Build
cd ~/workspace/smart-reply/app && source ../tools/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS

## Pass/fail (evidence)
1. assembleDebug exit 0 + APK size; copy to ~/workspace/smart-reply/SmartReply-v1.7-style.apk.
2. aapt badging versionName 1.7-style; apksigner digest = 9fd723014878f1402989618acc658e688577360908cb20a04460d56f535679e4.
3. grep: DEFAULT_STYLE_PROMPT and META_PROMPT constants present; style_prompt key in AppSettings; "{tone}" replacement in Prompt.kt; styleLen in GEN log code; clipboard copy code in MainActivity.
Max 3 build attempts. Report deviations, especially any change to prompt composition order.
