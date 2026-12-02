# TASK: Build Phase-1 MVP "SmartReply" (Beeper AI reply candidates, fully on-device)

## Context (decided design, do not re-litigate)
- Design: ~/workspace/smart-reply/DESIGN.md (v1.0). Spike result: ~/workspace/smart-reply/SPIKE_RESULT.md. Spike source (working, reuse patterns/code): ~/workspace/smart-reply/spike/app/src/main — NLS parsing, RemoteInput reply firing, group detection all PROVEN on device. Read SPIKE_RESULT.md first.
- New project in THIS dir (~/workspace/smart-reply/app). rootProject.name="SmartReply", :app only.
- applicationId/namespace: app.rei.smartreply. App label: SmartReply.
- Versions fixed: AGP 8.13.2, Kotlin 1.9.24, Gradle 8.14.3 (system binary), compileSdk 36, buildTools "36.0.0", minSdk 29 (raise ONLY if litertlm AAR demands it, report), targetSdk 36, Java 17.
- Deps: implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0") + framework. If 0.18.0 unresolvable, use "latest.release" once and report. NO androidx/compose otherwise. If Flow-based API forces coroutines, add org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1 and report; prefer blocking sendMessage() on worker threads.
- Build: cd ~/workspace/smart-reply/app && source ~/workspace/dvcam2003/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS

## LiteRT-LM API (verified from official docs)
- EngineConfig(modelPath=..., backend=Backend.GPU() /*or CPU()*/, cacheDir=cacheDir/litert path). Engine(config); engine.initialize() is SLOW (seconds) — background thread only. ONE engine per process.
- Conversation: engine.createConversation(ConversationConfig(systemInstruction=Contents.of(text), samplerConfig=SamplerConfig(topK=40, topP=0.9, temperature=0.8 /*Doubles*/))). Blocking: conversation.sendMessage(prompt) -> Message; use .toString()/text. sendMessageAsync emits CUMULATIVE text (avoid unless needed). Close conversation after each generation; engine stays.
- Model file (exact): repo litert-community/gemma-4-E2B-it-litert-lm, file "gemma-4-E2B-it.litertlm" (generic CPU/GPU build, 2.58GB). URL: https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm — do NOT use *_qualcomm_sm8750 or *-web variants.

## Data (SQLiteOpenHelper "smartreply.db", raw SQL, no Room)
- conversations(conv_key TEXT PK, title TEXT, category TEXT DEFAULT 'friend', updated_at INTEGER)
- messages(id INTEGER PK AUTOINCREMENT, conv_key TEXT, sender TEXT, is_mine INTEGER, body TEXT, msg_time INTEGER, UNIQUE(conv_key,sender,body,msg_time)) — ingest with INSERT OR IGNORE (Beeper re-posts accumulate duplicates; spike evidence).
- generations(id INTEGER PK AUTOINCREMENT, conv_key TEXT, snapshot_time INTEGER, snapshot_body TEXT, candidates TEXT /*newline-joined, 3*/, created_at INTEGER)
- sent_log(id PK, conv_key, body, sent_at)
- events(id PK, type TEXT, conv_key TEXT, created_at INTEGER) — types: shown, tap_send, send_ok, send_fail, discarded
- conv_key = "conv:" + title (1:1 partner name; v1 limitation, note in README). Ingest ONLY: pkg com.beeper.android AND template MessagingStyle AND reply action present AND NOT group (spike logic: official isGroupConversation OR (conversationTitle present AND >=2 distinct non-self senders)). Own messages: sender == selfName (spike: selfName from notification, e.g. "You") -> is_mine=1. Include EXTRA_MESSAGES + EXTRA_HISTORIC_MESSAGES.
- Retention: delete messages with msg_time older than 90 days, and per-conv keep newest 300; run on listener connect + after ingest.

## Pipeline
- App singletons (object holders w/ appContext): Store, ModelManager, Coordinator, AppLog (file app-log.txt, same pattern as spike SpikeLog).
- Coordinator: single ScheduledExecutorService. On eligible posted notification -> ingest -> cancel that conv's pending job + cancel its candidate notification (new message invalidates old candidates) -> schedule generation in 8s (DEBOUNCE_MS=8000).
- Generation job: snapshot = newest incoming message (msg_time, body) for conv. Build prompt (below). ModelManager.generate() with 30s timeout (Future.get; timeout -> log, abort). Parse output: split lines, trim, strip leading numbering/bullets/quotes, drop empties, drop lines >60 chars, dedupe, take first 3; if <2 valid -> log + abort silently. Save generation row, Presenter.show(), event 'shown', schedule auto-expire cancel at +30min.
- On Beeper notification REMOVED for a conv -> cancel pending job + candidate notification.

## Prompt (exact semantics; Japanese)
System instruction (constant, category preset + few-shot appended):
「あなたは本人の代わりにチャットの返信候補を作るアシスタントです。会話履歴を読み、本人がそのまま送れる返信候補を必ず3つ、各1行で出力してください。番号・記号・引用符・説明文は付けないでください。各候補は40字以内を目安に短くしてください。1つ目は短い相槌や肯定、2つ目は内容に応える本命の返信、3つ目は保留や確認の返信にしてください（内容的に不自然なら自然な別案で構いません）。返信は、最後に届いたメッセージと同じ言語で書いてください。履歴に書かれていない日時・場所・金額・約束を作り出してはいけません。日程やお金に関わることは、断定せず『確認します』のような言い方にしてください。絵文字は、相手が履歴で絵文字を使っている場合だけ使ってください。」
+ category preset line: friend=「口調: 友人向け。カジュアルで短く、敬語は使わない。」 family=「口調: 家族向け。柔らかく丁寧だが、堅すぎない。」 other=「口調: 中立で自然。過度に馴れ馴れしくしない。」
+ if sent_log for conv non-empty: 「本人が過去に実際に送った文の例（口調を真似てください）:」 + up to 5 recent sent texts, one per line prefixed "- ".
User prompt: history lines oldest->newest "相手: <body>" / "自分: <body>", newest 20 messages, total <=2400 chars (drop oldest beyond), then final line: 「この続きとして本人が送る返信候補を3行で出力してください。」

## ModelManager
- File: filesDir/models/gemma-4-E2B-it.litertlm. States: NONE, DOWNLOADING(pct), READY, LOADING, LOADED(backend), ERROR(msg). Listener callbacks for UI.
- Download: HttpURLConnection, follow redirects, stream to .part with progress (contentLength), rename on success; cancel support minimal (flag). Runs on background executor. Also import: ACTION_OPEN_DOCUMENT copy into place.
- ensureEngine(): synchronized; if engine==null create EngineConfig(modelPath, backend=try GPU() catch Throwable -> CPU(), cacheDir). initialize(). Log chosen backend. On GPU AND CPU both failing -> ERROR state, log stacktrace first line.
- generate(system, user): ensureEngine, create conversation (SamplerConfig above), sendMessage blocking, return text. Serialize ALL generations through one single-thread executor in Coordinator (no concurrent conversations).
- Idle unload: after each generate, (re)schedule engine close in 10 min (IDLE_UNLOAD_MS=600000) on scheduler; close+null engine then.

## Presenter + Sender (safety per design §8)
- Channel "candidates" IMPORTANCE_LOW (no sound/vibration), channel "notices" IMPORTANCE_DEFAULT.
- Candidate notification: id = conv_key.hashCode(); small icon android.R.drawable.ic_dialog_email; title = partner title; text = newest incoming body (truncate 80 chars); contentIntent = MainActivity; action: Notification.Action.Builder(0,"返信候補", pi).addRemoteInput(RemoteInput.Builder("sr_choice").setLabel("返信候補").setChoices(candidates array).setAllowFreeFormInput(false).setEditChoicesBeforeSending(RemoteInput.EDIT_CHOICES_BEFORE_SENDING_DISABLED).build()).build(). pi = PendingIntent.getBroadcast(requestCode=generationId, Intent(SendReceiver).putExtra conv_key, generation_id, FLAG_UPDATE_CURRENT or FLAG_MUTABLE).
- SendReceiver (exported=false): chosen = RemoteInput.getResultsFromIntent(intent)?.getCharSequence("sr_choice") ?: return; goAsync -> Sender.verifyAndSend.
- verifyAndSend(convKey, generationId, chosen):
  1. generation row must exist (else stop).
  2. Re-resolve current Beeper notification via listener instance activeNotifications: parse -> conv_key match + reply action present. Missing -> event send_fail + notice「送信できませんでした（元の通知が見つかりません）: <chosen>」.
  3. Its newest incoming (msg_time, body) must EQUAL generation snapshot. Mismatch -> event discarded + cancel candidate notif + notice「新しいメッセージが届いたため候補を破棄しました」. DO NOT SEND.
  4. Else fire via spike ReplySender logic. Success -> sent_log insert, events tap_send+send_ok, append own message to store (is_mine=1, sender=selfName, body=chosen, msg_time=now), cancel candidate notif. Failure -> event send_fail + notice with chosen text.

## MainActivity (functional plain Views, like spike)
1. Setup: notification-access status+button; POST_NOTIFICATIONS; battery-optimization exemption status + button (ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, package: uri).
2. Model: state text + ProgressBar; buttons ダウンロード（約2.58GB・Wi-Fi推奨と明記）/ ファイルから取り込む / 削除. Button 「サンプルで生成テスト」: runs generator on built-in sample history (friend chat: 相手「土曜ひま？」自分「いまのとこ空いてるよ」相手「じゃあ昼から渋谷でランチしない？ 新しい店できたんだって」) bypassing debounce, shows resulting 3 candidates in UI text + log. Disabled unless model READY.
3. Conversations: rows = title, category Spinner（友人/家族/その他 -> friend/family/other, save on change), message count, last candidates preview, button 「今すぐ候補生成」 (manual trigger: same generation job immediately, requires stored history + model READY).
4. Stats: counts from events (shown / tap_send / send_ok) + rate text.
5. Data: 「全データを削除」 (clear all tables + cancel candidate notifications, confirm via simple dialog), log view (tail) + 「ログを共有」 + 「ログ消去」.
- Refresh UI on resume + via simple callbacks (model state, after generation shown).

## Manifest
- Permissions: INTERNET, POST_NOTIFICATIONS. (INTERNET is for model download only — state in README.)
- MainActivity exported=true LAUNCHER; listener service as spike (BIND_NOTIFICATION_LISTENER_SERVICE); SendReceiver exported=false; CandidateReceiver NOT needed (that's spike-only).

## README.md (Japanese)
Setup order (install -> notification access -> battery exemption -> model download 2.58GB Wi-Fi -> sample test -> real flow), category meaning, stats meaning, known limitations: conv_key=partner name (same-name contacts merge), groups excluded by design, generation needs app process alive (battery exemption recommended), INTERNET used only for model download, model A/B (Qwen) comes later.

## Pass/fail (evidence, not claims)
1. assembleDebug exit 0 + APK byte size.
2. aapt dump badging: package app.rei.smartreply; uses-permission lines include INTERNET and POST_NOTIFICATIONS.
3. aapt xmltree: listener service + BIND_NOTIFICATION_LISTENER_SERVICE + SendReceiver present.
4. grep evidence lines: litertlm dependency in app/build.gradle.kts; EDIT_CHOICES_BEFORE_SENDING_DISABLED in sources; constants DEBOUNCE_MS=8000 (or 8_000), 90-day retention, IDLE_UNLOAD present.
5. Report deviations: coroutines needed? minSdk raised? GPU fallback implemented where? prompt stored where (file/const)? Max 4 build attempts; on dependency resolution failure report exact error.
