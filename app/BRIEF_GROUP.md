# TASK: SmartReply v1.1 — add group conversation support

## Context
Existing working MVP in THIS project (~/workspace/smart-reply/app, package app.rei.smartreply, versionName 1.0-mvp). Read DESIGN.md §4/§12 updates at ~/workspace/smart-reply/DESIGN.md and MVP_RESULT.md first. Rita's Beeper usage is group-centric; 1:1 is rare. User premises (verbatim substance, MUST shape the implementation):
- Replies are mainly to friends or family.
- NO mentions in candidates. Do NOT write candidates that address/call out a specific person — such phrasing is unnatural in these chats. Candidates are natural reactions to the room/flow, written as Rita himself joining the conversation.
Sender names in history are for the MODEL's context understanding only, never echoed as addressing in output.

## Changes (surgical, keep everything else working)
1. **Classification instead of exclusion**: Parsed keeps detecting group (official flag OR heuristic, as now). Store is_group on the conversation. Eligibility becomes: MessagingStyle + reply action + (NOT group OR groupEnabled). groupEnabled = SharedPreferences "settings" key "group_enabled", default FALSE. When a group notification is skipped because the toggle is OFF, log reason=group_disabled (distinct from other skips).
2. **DB migration**: DB version 1 -> 2. conversations ADD COLUMN is_group INTEGER NOT NULL DEFAULT 0 via onUpgrade ALTER TABLE. conv_key for groups: "grp:" + (conversationTitle if non-blank else title). 1:1 stays "conv:" + title. On ingest of a group, log a POSTED line including title AND conversationTitle raw values (needed to verify Beeper's group notification shape from device logs).
3. **Prompt (Prompt.kt)**: add a group variant.
   - History lines: own messages "自分: <body>", others "<senderName>: <body>" (real sender names, context only).
   - System instruction: base text unchanged + group addendum (exact semantics): 「これはグループチャットです。特定の相手へのメンションや呼びかけ（名前を挙げて話しかける書き方）はしないでください。誰か一人に宛てるのではなく、その場の流れへの自然な反応として、相槌・感想・短いコメントを書いてください。直近の発言の流れに乗ってください。」
   - Category presets and few-shot (sent_log) apply unchanged. Default category for new group conversations: 'friend'.
4. **Presenter for groups**: candidate notification title = group display name (conversationTitle else title). text = newest incoming body only (no sender prefix). Everything else (chips, action, expiry) unchanged.
5. **Sender verification**: unchanged (snapshot = newest incoming (time, body) equality). Must work with grp: conv_keys via the same re-resolution path.
6. **MainActivity**: add a Switch 「グループチャットでも候補を出す」 bound to group_enabled pref in the setup section. Conversation rows show a [グループ] tag when is_group=1. Add second sample button 「グループのサンプルで生成テスト」: built-in sample (category friend): 田中「週末ひま？」佐藤「私は空いてる」自分「俺もいける」田中「じゃあ3人で焼肉行こう」 -> generate with the GROUP prompt path, show candidates + log with marker SAMPLE-GROUP. Existing 1:1 sample test unchanged.
7. **Version**: versionName "1.1-group", versionCode 2.

## Untouched
Debounce 8s, retention 90d, idle unload, model/download flow, stats events, safety discard behavior, 1:1 prompt path (byte-identical output construction for 1:1).

## Build
cd ~/workspace/smart-reply/app && source ../tools/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS
(Note: this project builds with ../tools/env.sh — the local truststore env created in Phase 1. Reuse it.)

## Pass/fail (evidence)
1. assembleDebug exit 0 + APK byte size.
2. aapt badging: versionName 1.1-group.
3. grep evidence: "group_enabled" pref usage; is_group in Store DDL + migration; group addendum key phrase 「メンションや呼びかけ」 in Prompt.kt; SAMPLE-GROUP log marker.
4. README: add a short v1.1 section (toggle location, group behavior, no-mention premise).
Max 3 build attempts. Report deviations explicitly.
