# TASK: SmartReply v1.3 — per-conversation tone routing

## Spec (Rita)
- Base voice for ALL tones: like Rita's everyday chat — short, conclusion-first, no long preambles, not stiff.
- Each conversation (sender or group) has a tone category the USER sets in the app: casual / neutral / polite. Polite must NOT be overly formal.
- On notification, route by the stored category for that conversation. Unset conversation defaults to neutral.

## Changes
1. **DB v3 -> v4**: conversations ADD COLUMN tone TEXT NOT NULL DEFAULT 'neutral'. Store: getTone(convKey): String (default 'neutral'), setTone(convKey, tone), listConversationsForUi(): rows (conv_key, title, is_group, tone) ordered by updated_at DESC.
2. **Prompt.kt**: build(...) gains a tone parameter. Tone instruction block (append base-voice line to every tone):
   - base (all tones): 「文は短く、結論から書いてください。くどい前置き、説明口調、過剰な相槌は禁止です。」
   - casual: 「親しい友人同士のチャットのような文体にしてください。タメ口で、短く自然に。堅い言い回しは禁止です。」
   - neutral: 「砕けすぎず堅すぎない、中間の文体にしてください。基本は普通体で、無難で自然な言い回しにしてください。」
   - polite: 「です・ます調にしてください。ただし過度にかしこまらないでください。『承知いたしました』のような過剰な敬語、謝罪やクッション言葉の多用は禁止です。簡潔に。」
   Tone comes from the conversation setting now. Keep Category (friend/family/other) ONLY for few-shot selection; remove/replace any category-based tone wording in the prompt so tone has a single source.
3. **Coordinator**: tone = Store.getTone(convKey); pass into Prompt.build for both 1:1 and group prompts. GEN log line gains tone=<value>.
4. **MainActivity UI** — new section 「トーン設定」 (framework views only, no Compose):
   - Sample-tone selector: 3 buttons row (カジュアル/ニュートラル/敬体), persisted in SharedPreferences key sample_tone (default neutral). The two sample-generation buttons use the selected sample tone.
   - Conversation list: one row per conversation from listConversationsForUi(): label = (グループ) or (個人) + title; three small buttons カジュアル/ニュートラル/敬体 with the current one visually marked (e.g. disabled+bold or background). Tap -> Store.setTone + AppLog "TONE conv=<key> tone=<value>" + refresh marks. Build rows in onResume so new conversations appear after notifications arrive.
   - If no conversations yet, show a hint line 「会話が蓄積されるとここに表示されます」.
5. **Version**: versionCode 4, versionName "1.3-tone". Pinned signing unchanged. README: short v1.3 section (Japanese) describing tone routing + default.

## Untouched
Reaction rule (v1.2), debounce, group toggle/logic, model flow, stats, expiry, send verification.

## Build
cd ~/workspace/smart-reply/app && source ../tools/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS

## Pass/fail (evidence)
1. assembleDebug exit 0 + APK size; copy to ~/workspace/smart-reply/SmartReply-v1.3-tone.apk.
2. aapt badging versionName 1.3-tone; apksigner digest = 9fd723014878f1402989618acc658e688577360908cb20a04460d56f535679e4.
3. grep: tone DDL (create + upgrade), the 4 tone instruction strings in Prompt.kt, "tone=" in GEN log code, setTone call from MainActivity.
Max 3 build attempts. Report deviations.
