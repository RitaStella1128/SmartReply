# TASK: SmartReply v1.3.1 — remove the inert category dropdown (Rita: 消して)

## Change
- MainActivity conversation rows currently show a 友人/家族/その他 category dropdown that no longer affects anything since v1.3. Remove it from the UI completely, plus any listener/wiring code used only by that dropdown.
- Do NOT change the DB schema (categories column may stay, unused — no migration).
- If Category.kt becomes fully unreferenced after this, delete the file; if anything still references it, leave it and say so.
- Everything else unchanged (tone UI stays exactly as in v1.3).

## Version
versionCode 5, versionName "1.3.1". Pinned signing unchanged. README: one-line v1.3.1 note.

## Build
cd ~/workspace/smart-reply/app && source ../tools/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS

## Pass/fail (evidence)
1. assembleDebug exit 0 + APK size; copy to ~/workspace/smart-reply/SmartReply-v1.3.1.apk.
2. aapt badging versionName 1.3.1; apksigner digest = 9fd723014878f1402989618acc658e688577360908cb20a04460d56f535679e4.
3. grep: no category Spinner/dropdown code remains in MainActivity.kt (show the grep pattern + 0 matches); tone UI code (setTone) still present.
Max 3 build attempts. Report deviations.
