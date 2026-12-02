# TASK: Build Phase-0 spike Android app (Beeper notification reply feasibility)

## Goal
Minimal sideloaded app proving on a real device: (1) Beeper (com.beeper.android) notifications expose a RemoteInput reply action readable via NotificationListenerService, (2) a fixed test text can be sent by filling that RemoteInput and firing the original PendingIntent without opening Beeper, (3) group conversations can be detected and excluded. NO LLM in this spike.

## Location / project
- Create project in THIS directory (~/workspace/smart-reply/spike). rootProject.name="SmartReplySpike", single module :app.
- applicationId + namespace: app.rei.smartreply.spike
- Versions (known-good in this sandbox, do not change): AGP 8.13.2, Kotlin 1.9.24, Gradle 8.14.3 (system binary, no wrapper download), compileSdk 36, buildToolsVersion "36.0.0", minSdk 29, targetSdk 36, Java 17.
- FRAMEWORK ONLY: zero androidx/compose dependencies (platform APIs suffice: android.service.notification.NotificationListenerService, android.app.RemoteInput). Plain Views UI, no Compose.
- gradle.properties: copy the pattern from ~/workspace/dvcam2003/gradle.properties (in-process kotlin compiler, workers.max=2, jvmargs line).

## Build command (exact)
cd ~/workspace/smart-reply/spike && source ~/workspace/dvcam2003/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS
(env.sh sets JAVA_HOME/ANDROID_HOME/proxy/truststore; GFLAGS must be eval-expanded.)

## Functional spec
### SpikeListener : NotificationListenerService
- Only process packageName == "com.beeper.android"; ignore everything else completely.
- onNotificationPosted / onNotificationRemoved: parse + store + log.
- Parse from sbn.notification: extras EXTRA_TITLE, EXTRA_TEXT, EXTRA_BIG_TEXT, EXTRA_CONVERSATION_TITLE ("android.conversationTitle"), EXTRA_IS_GROUP_CONVERSATION ("android.isGroupConversation"), EXTRA_TEMPLATE; MessagingStyle messages from EXTRA_MESSAGES ("android.messages") and EXTRA_HISTORIC_MESSAGES ("android.messages.historic"): each Bundle -> text, time, sender, sender_person (Person: name + isBot), dataMimeType presence.
- Actions: for each Notification.Action: title, semanticAction, hasActionIntent, remoteInputs[] each {resultKey, label, allowFreeFormInput, choices[]}.
- In-memory store: companion-object ConcurrentHashMap<sbn.key, Captured> holding the live StatusBarNotification + parsed fields; static service-instance ref set on onListenerConnected (also refresh store from activeNotifications there).
- Log: append timestamped human-readable block per event to filesDir/spike-log.txt (synchronized writes) AND Logcat tag "Spike". Include a clear "REPLY-ACTION: resultKey=..., label=..." line or "REPLY-ACTION: NONE".

### ReplySender (object)
- pickReplyAction(actions): prefer RemoteInput whose resultKey contains "reply" (ignore case) or action title/label contains "返信" or "Reply"; fallback: first action having a free-form RemoteInput.
- send(context, captured, text): build Intent(), RemoteInput.addResultsToIntent(action.remoteInputs, intent, Bundle with resultKey->text for the chosen input; if multiple inputs, fill chosen one only), action.actionIntent.send(context, 0, intent). Catch PendingIntent.CanceledException and any Exception -> log + return failure reason. Log success/failure to spike-log.txt.

### MainActivity (functional only)
- Top: notification-access status (granted? via NotificationManagerCompat.getEnabledListenerPackages or flat Settings.Secure "enabled_notification_listeners" contains package) + button opening Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS. POST_NOTIFICATIONS runtime permission request on start (needed for own test notifications).
- Section "Beeper通知（返信可能なもの）": list captured notifications from store: conversation title or title, latest message text (last MessagingStyle message else EXTRA_TEXT), isGroup flag, hasReplyAction. Per item button 「固定文でテスト送信」: DISABLED when isGroup or no reply action (label shows reason). On tap: ReplySender.send with fixed text "（テスト）返信候補アプリからのテスト送信です". Toast + log the outcome. Button 「再読み込み」 refreshes from service activeNotifications.
- Section "候補UIテスト": button A posts own notification: Notification.Action with RemoteInput.Builder(resultKey="ui_test_reply").setLabel("返信候補").setChoices(arrayOf("了解です","ありがとうございます","あとで返信します")).setAllowFreeFormInput(false).setEditChoicesBeforeSending(RemoteInput.EDIT_CHOICES_BEFORE_SENDING_DISABLED), PendingIntent.getBroadcast to CandidateReceiver with FLAG_MUTABLE|FLAG_UPDATE_CURRENT. Button B posts own notification with 3 plain actions (same 3 texts, no RemoteInput) -> same receiver via distinct intent extra. Both notifications: channel "spike_ui" (create, IMPORTANCE_DEFAULT), small icon android.R.drawable.ic_dialog_email, contentTitle "候補UIテスト", autoCancel.
- CandidateReceiver : BroadcastReceiver (exported=false): reads RemoteInput.getResultsFromIntent(intent)?.getCharSequence("ui_test_reply") or extra "choice"; logs "UI-TEST-TAP: <value> via=<A/B>" to spike-log.txt + Toast.
- Section "ログ": multiline monospace TextView (scrollable) showing spike-log.txt tail (last ~400 lines), buttons 「ログを共有」 (ACTION_SEND text/plain with full log text) and 「ログ消去」 (truncate file + clear store display).

### Manifest
- MainActivity exported=true, LAUNCHER.
- SpikeListener: exported=true, permission android.permission.BIND_NOTIFICATION_LISTENER_SERVICE, intent-filter android.service.notification.NotificationListenerService.
- CandidateReceiver exported=false.
- Permissions: POST_NOTIFICATIONS only. NO INTERNET permission.

### README.md (Japanese, in project root)
Install steps (adb install / file install), grant notification access, how to run the 3 checks (1:1 reply send, group exclusion, UI test A/B), how to share the log back. State pass criteria from Goal verbatim.

## Pass/fail (report as evidence, not claims)
1. gradle assembleDebug exit code 0.
2. app/build/outputs/apk/debug/app-debug.apk exists; report exact byte size.
3. aapt (~/workspace/dvcam2003/tools/android-sdk/build-tools/36.0.0/aapt) dump badging on the APK: report package name + sdkVersion lines.
4. aapt dump xmltree APK AndroidManifest.xml | grep shows SpikeListener service + BIND_NOTIFICATION_LISTENER_SERVICE.
Report format: short summary + the 4 evidence items + any deviations/blockers. If build fails: fix within scope (versions above are fixed; adjust code, not versions) and retry, max 3 build attempts, then report the failing output.
