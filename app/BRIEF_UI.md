# TASK: SmartReply v1.3.2 — tidy the app screen appearance (Rita request)

## Design freedom (explicit)
Visual/layout design is YOUR call — spacing, grouping, typography sizes, colors, button styling, section presentation. Make the single-screen settings/status UI look clean and coherent, like a finished utility app. Do not ask; decide.

## Hard constraints (functional, non-negotiable)
- Keep the current tech: programmatic framework views only. NO new dependencies, no Compose, no XML layout migration if it risks behavior. (Design within what programmatic views + drawables/styles can do.)
- Every existing function stays reachable and working, with the same behavior and the same AppLog strings: model status + download/re-download button, notification-access button, battery-optimization button, group toggle, tone settings (sample-tone selector, per-conversation 3-button tone rows, refresh on resume), sample-generate buttons (1:1 and group), generate-now button, stats line, log view (scrollable, selectable/copyable text must remain).
- Japanese label wording: keep the meaning; minor shortening for layout is fine.
- Log view must stay readable as monospace log text.
- No DB/logic changes outside MainActivity presentation (Store/Coordinator/Prompt/Sender untouched except imports if truly needed).
- Dark background devices: ensure text remains readable (use theme/default colors or explicit colors that work on the default window background).

## Version
versionCode 6, versionName "1.3.2" (includes the v1.3.1 dropdown removal already in the tree). Pinned signing unchanged. README: one-line v1.3.2 note + fix the stale category-dropdown descriptions you flagged earlier (remove/replace them).

## Build
cd ~/workspace/smart-reply/app && source ../tools/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS

## Pass/fail (evidence)
1. assembleDebug exit 0 + APK size; copy to ~/workspace/smart-reply/SmartReply-v1.3.2.apk.
2. aapt badging versionName 1.3.2; apksigner digest = 9fd723014878f1402989618acc658e688577360908cb20a04460d56f535679e4.
3. grep: Store.setTone call still in MainActivity; no category Spinner code (pattern from v1.3.1 brief) = 0 matches; list the sections present in the new UI in your report (so Rei can describe it to Rita).
Max 3 build attempts. Report what design choices you made, briefly.
