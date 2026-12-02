# Phase 0 スパイク結果（2026-11-18 実機検証、Galaxy S25）

判定: **合格**（本丸2条件は証拠あり。グループ実物のみ未確認で MVP 中に確認）

## 証拠（Rita共有のスクリーンショット＋ログ 12:17–12:18）
1. 返信アクション取得: Beeper 1対1通知（MessagingStyle）に actions[3] = Reply / Mark as Read / Mute。Reply の RemoteInput は resultKey=`key_text_reply`、allowFreeFormInput=true。
   → 合格条件① 成立。
2. 送信: 12:18:46 SEND SUCCESS（PendingIntent 発火成功）。直後 12:18:47 に元通知が REMOVED された = Beeper が返信として処理した挙動。
   → 合格条件② はログ上成立（チャット画面への表示は Rita の目視確認待ち）。
3. グループ判定: 当該通知は official flag=false / heuristic（title無し・送信者1名）=false → excluded=false で正しく 1対1 判定。グループ実物の通知サンプルは未取得 → 合格条件③ は判定ロジックの動作まで確認、実物は MVP 利用中に確認する。
4. 候補UI（D5決定）: 方式A（RemoteInput.setChoices のチップ）が One UI でネイティブ風チップとして描画され、3件とも全文表示。方式B（アクションボタン）は横並びで中央が省略された。
   → **D5 は方式A採用で確定**。方式B はフォールバックとして保持。

## MVPへの申し送り（ログから判明）
- Beeper は会話でない要約通知（"You may have unread messages"、template=null、アクション無し）も出す → MessagingStyle かつ返信アクション有りの通知だけを対象にする。
- MessagingStyle の messages は再投稿ごとに累積し、同一文が重複し得る（time+sender+text で dedupe が必要）。
- selfName は "You"（Beeper の自己表示名）。履歴内の自発言判定に使える。
- 履歴には相手の過去メッセージも含まれる（このサンプルでは2件）。蓄積設計の前提どおり。
