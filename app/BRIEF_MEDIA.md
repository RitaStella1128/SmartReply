# TASK: SmartReply v1.6 — media-only messages count as non-talk (Rita approved 2026-11-19)

## Rule extension (same simple rule as v1.2, wider net)
The v1.2 gate already skips generation when everything accumulated since the last generation is non-talk (stored in messages.is_reaction). Extend WHAT counts as non-talk to include media-only messages:
- A message is MEDIA-NON-TALK when any of:
  1. It has a media attachment (MessagingStyle Message dataUri != null OR dataMimeType != null) AND its body is blank/null.
  2. Its trimmed body EXACTLY equals (case-insensitive) one of the placeholder strings: "Sent a picture", "Sent an image", "Sent a photo", "Sent a sticker", "Sent a video", "Sent a file", "Sent a voice message", "Sent an audio message", "写真を送信しました", "画像を送信しました", "スタンプを送信しました", "動画を送信しました", "ファイルを送信しました".
- NOT non-talk: media attachment WITH any other real text (caption) -> talk. Placeholder match must be whole-body, never substring.

## Implementation
- Parsed.Msg gains hasMedia: Boolean (from dataUri/dataMimeType at parse time, both in ListenerService parse paths).
- Classifier: keep ReactionClassifier for reactions; add MediaClassifier.isMediaOnly(msg) with the rules above. The stored flag (existing is_reaction column — do NOT rename the column, no DB migration) now means "non-talk": ingest stores is_reaction = isReaction(body) || isMediaOnly(msg). Kotlin-side, rename usages/comments to nonTalk where practical without churn.
- Logging at ingest (newly stored only): REACTION body=<...> stays; add MEDIA body=<truncated 50> hasMedia=<bool> when media-classified.
- Everything downstream (generation gate newestNewTalk, prompt history exclusion, Sender newestIncomingTalk) already keys on the flag — verify each query/call site uses it, list them in your report.
- GEN-SKIP reason string unchanged (no_new_talk).

## Version
versionCode 9, versionName "1.6-media". DB version unchanged (5). Pinned signing unchanged. README: v1.6 note.

## Build
cd ~/workspace/smart-reply/app && source ../tools/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS

## Pass/fail (evidence)
1. assembleDebug exit 0 + APK size; copy to ~/workspace/smart-reply/SmartReply-v1.6-media.apk.
2. aapt badging versionName 1.6-media; apksigner digest = 9fd723014878f1402989618acc658e688577360908cb20a04460d56f535679e4.
3. grep: MediaClassifier with the placeholder list; hasMedia in Parsed.kt; "MEDIA body=" log string; DB version still 5.
Max 3 build attempts. Report deviations.
