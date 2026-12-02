# TASK: SmartReply v1.4 — rename polite tone to スマート + tighten it; log becomes accordion (hidden by default)

## 1. Tone rename: polite -> smart (label スマート)
- Internal key 'polite' becomes 'smart' everywhere (Prompt.kt, Store, MainActivity, SharedPreferences sample_tone).
- Migration: DB v4 -> v5: UPDATE conversations SET tone='smart' WHERE tone='polite'. Prefs: when reading sample_tone, map stored 'polite' to 'smart' and rewrite it.
- UI labels: the tone selector buttons read カジュアル / ニュートラル / スマート (both in sample-tone selector and per-conversation rows). No user-visible 敬体 string may remain.
- GEN/SAMPLE log lines will now show tone=smart.

## 2. Tighten the smart tone instruction (Rita: current polite feels too loose)
Replace the smart instruction with (keep the shared base-voice line):
「丁寧な文体にしてください。文末は『です・ます』で統一し、『してます』『してる』のような縮約形は使わないでください。『いいね』のようなタメ口の相槌や感嘆は禁止です。ただし尊敬語・謙譲語を重ねた過剰な敬語や、堅すぎるビジネス文面にはしないでください。簡潔に。」
Casual and neutral instructions unchanged.

## 3. Log accordion (Rita: default hidden)
- In the データとログ section, the log area becomes an accordion: a tappable header row (e.g. 「ログ」 + ▸/▾ indicator) that expands/collapses the log content. DEFAULT = collapsed (log text not visible when the screen opens).
- The log action buttons (ログを共有 / ログ消去 / ログ更新) go INSIDE the expandable area, above the log text. Log text stays monospace/selectable when expanded.
- Implementation is your choice within programmatic views; no logic/AppLog changes.

## Version
versionCode 7, versionName "1.4-smart". Pinned signing unchanged. README: v1.4 note + replace 敬体 wording with スマート and the tightened description.

## Build
cd ~/workspace/smart-reply/app && source ../tools/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS

## Pass/fail (evidence)
1. assembleDebug exit 0 + APK size; copy to ~/workspace/smart-reply/SmartReply-v1.4-smart.apk.
2. aapt badging versionName 1.4-smart; apksigner digest = 9fd723014878f1402989618acc658e688577360908cb20a04460d56f535679e4.
3. grep: migration UPDATE ... 'smart' ... 'polite' in Store.kt; new smart instruction string in Prompt.kt; 敬体 occurrences in MainActivity.kt = 0; log container initial visibility GONE/collapsed in MainActivity code.
Max 3 build attempts. Report deviations.
