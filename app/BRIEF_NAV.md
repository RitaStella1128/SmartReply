# TASK: SmartReply v1.5 — restructure into 3 tabs with bottom navigation (Rita)

## Structure (exactly 3 tabs)
1. Tab 1: セットアップ + モデル + 生成テスト (the three current cards, in that order)
2. Tab 2: 会話 (conversation blocks, newest first — current ordering, NO recency filter)
3. Tab 3: 統計 + ログ (stats card + the log accordion from v1.4, still collapsed by default)

## Design freedom
Tab labels, icons/text, bar styling, active-tab indication: your call, consistent with the v1.3.2 card design language (light/dark pairs included).

## Hard constraints
- Programmatic framework views ONLY. No new dependencies (no Material library — build the bottom bar from framework views), no Compose.
- Each tab is an independent scroll view whose instance and scroll position survive tab switches (create once, toggle visibility; do not rebuild screens on switch).
- ALL existing functions/behaviors/AppLog strings preserved: setup status rows + buttons, group toggle, model status/progress/download/import/cancel/delete, sample-tone selector + both sample buttons + result box, per-conversation tone rows + generate-now, stats, log accordion + its 3 buttons, delete-all-data (keep it in tab 3, red, separated).
- Live updates must keep working regardless of the visible tab: model download progress, status texts, conversation list rebuild on resume / on data change (rebuild content of tab 2 even while hidden).
- Initial tab: 会話 (tab 2). Exception: if the model file is not present yet (first-run), open on tab 1.
- The v1.4 log accordion default-collapsed behavior stays (per screen open).

## Version
versionCode 8, versionName "1.5-nav". Pinned signing unchanged. README: v1.5 note describing the 3-tab layout; update section names to match.

## Build
cd ~/workspace/smart-reply/app && source ../tools/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS

## Pass/fail (evidence)
1. assembleDebug exit 0 + APK size; copy to ~/workspace/smart-reply/SmartReply-v1.5-nav.apk.
2. aapt badging versionName 1.5-nav; apksigner digest = 9fd723014878f1402989618acc658e688577360908cb20a04460d56f535679e4.
3. Report: the 3 tab labels chosen; grep Store.setTone still present in MainActivity; AppLog strings unchanged vs v1.4 (state how you checked).
Max 3 build attempts. Report deviations.
