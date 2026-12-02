# TASK: SmartReply v1.2 — simple reaction rule

## Rule (Rita, verbatim substance — keep it this simple, no extra cases)
- If the notifications accumulated since the last generation are ONLY reactions -> no candidates.
- If they contain any real talk (normal message) -> candidates as usual.
- Reply target (snapshot) = newest TALK message. Reactions never count as history messages in the prompt.

## Changes
1. **DB v2 -> v3** (onUpgrade):
   - messages ADD COLUMN is_reaction INTEGER NOT NULL DEFAULT 0
   - conversations ADD COLUMN last_gen_snapshot_time INTEGER NOT NULL DEFAULT 0
2. **ReactionClassifier** (new file): isReaction(body: String?): Boolean. TRUE when:
   - trimmed body is non-empty, consists only of emoji graphemes and whitespace, grapheme count <= 4. Emoji test per codepoint: Character.getType == OTHER_SYMBOL, or codepoint in 0x1F000..0x1FAFF, 0x2600..0x27BF, or is one of: variation selector 0xFE0F, ZWJ 0x200D, keycap 0x20E3, skin tones 0x1F3FB..0x1F3FF, regional indicators 0x1F1E6..0x1F1FF. Use BreakIterator for grapheme counting.
   - OR body matches any regex (case-insensitive): ".*\\breacted\\b.*", ".*リアクション(しました|した).*"
   When TRUE during ingest, log: REACTION body=<truncated 50 chars>.
3. **Ingest**: compute is_reaction per message, store it. POSTED log line gains: newestBody=<newest message body truncated 50> newestReaction=<true/false>.
4. **Coordinator generation gate**: at fire time, newTalk = incoming (is_mine=0) messages of conv with msg_time > conversations.last_gen_snapshot_time AND is_reaction=0. If newTalk is empty -> log "GEN-SKIP conv reason=no_new_talk" and stop (covers reactions-only). Else snapshot = newest newTalk message; prompt history = messages with is_reaction=0 only (newest 20, existing char cap). After a generation is SHOWN, set last_gen_snapshot_time = snapshot.msg_time. Also advance last_gen_snapshot_time when an own (is_mine=1) message newer than it is ingested (baseline reset after Rita speaks).
5. **Sender verification**: when re-resolving the live notification, the "newest incoming" for snapshot comparison = newest incoming message with is_reaction=0 in the live parse (reactions arriving after generation must not discard valid candidates, and must not enable sending against a reaction). If live newest talk != snapshot -> existing discard path.
6. **Version**: versionCode 3, versionName "1.2-reaction". Signing stays the pinned config. README: short v1.2 section stating the rule.

## Untouched
Debounce, group logic + toggle, prompts (except history now excludes reactions), model flow, stats, expiry, group/1:1 classification.

## Build
cd ~/workspace/smart-reply/app && source ../tools/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS

## Pass/fail (evidence)
1. assembleDebug exit 0 + APK size.
2. aapt badging versionName 1.2-reaction, and apksigner digest still 9fd723014878f1402989618acc658e688577360908cb20a04460d56f535679e4 (pinned key).
3. grep: is_reaction DDL + last_gen_snapshot_time DDL; "GEN-SKIP" + "no_new_talk"; ReactionClassifier class; newestBody in POSTED log code.
Max 3 build attempts. Report deviations.
