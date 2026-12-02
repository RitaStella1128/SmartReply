# SmartReply Spike（Phase-0）

Beeper の通知から、Beeper を開かずに返信できるかを実機で確かめるための最小アプリです。LLM は使いません。通信もしません（INTERNET 権限なし）。

## 合格条件（Goal 原文）
Minimal sideloaded app proving on a real device:
1. Beeper (com.beeper.android) notifications expose a RemoteInput reply action readable via NotificationListenerService,
2. a fixed test text can be sent by filling that RemoteInput and firing the original PendingIntent without opening Beeper,
3. group conversations can be detected and excluded.

NO LLM in this spike.

## インストール
- **adb の場合**: `adb install -r app-debug.apk`
- **ファイルから入れる場合**: `app-debug.apk` を端末にコピーし、ファイルアプリで開いてインストールします。「提供元不明のアプリ」の許可を求められたら、そのアプリにだけ許可してください。
- 初回起動時に「通知の送信」の許可を求められたら「許可」を選びます（候補UIテストの通知を出すのに使います）。

## 通知アクセスを許可する
1. アプリを開いて「通知アクセス設定を開く」を押します。
2. 一覧から「SmartReply Spike」をオンにします。
   - Android 13 以降でオンにできないとき: 設定 → アプリ → SmartReply Spike → 右上の︙ →「制限付き設定を許可」を押してから、もう一度オンにします。
3. アプリに戻り、上部が「通知アクセス: 許可済み / リスナー接続: 接続中」になっていれば準備完了です。

## チェック 1: 1対1の会話へテスト送信
1. 別の端末か別のアカウントから、自分宛てに Beeper で **1対1** のメッセージを送ってもらいます（通知を開いたり消したりしないでください）。
2. アプリの「Beeper通知（返信可能なもの）」に表示されます。出ないときは「再読み込み」を押します。
3. 項目に「返信アクション: あり」と出ていることを確認します（＝合格条件1）。
4. 「固定文でテスト送信」を押します。送られる文は「（テスト）返信候補アプリからのテスト送信です」です。
5. 相手側に、この文が届いたかを確認します（＝合格条件2）。Beeper の画面が開かなければ「開かずに送信」できています。

## チェック 2: グループ会話の除外
1. Beeper の **グループ** 会話にメッセージを送ってもらいます（できれば2人以上から）。
2. その項目のボタンが「グループのため送信不可」になり、押せないことを確認します（＝合格条件3）。
3. 項目には判定の根拠が2つ表示されます。
   - 公式フラグ: 通知に付いている `android.isGroupConversation` の値
   - 推定: 会話タイトルがあり、かつ自分以外の送信者が2人以上いるか
   どちらかが当てはまればグループとして扱います。どちらが効いたかはログにも別々に記録されます。

## チェック 3: 候補UIテスト（A / B）
返信候補を通知でどう見せるのが使いやすいかを比べるためのテストです。Beeper には何も送りません。
- 「A: RemoteInput選択肢つき通知を出す」→ 通知の「返信候補」を押すと、3つの候補（了解です／ありがとうございます／あとで返信します）が出ます。1つ選びます。
- 「B: 3つのボタンつき通知を出す」→ 通知に3つのボタンが並びます。1つ押します。
- どちらも、押した内容が Toast とログに「UI-TEST-TAP: 〈選んだ文〉 via=A／B」と残ります。使いやすさの感想をメモしておいてください。

## ログを返す
1. 「ログ」セクションの「ログを共有」を押し、メールやメッセージアプリなどで送ってください（ログの全文がテキストで渡ります）。
2. ログには通知のタイトル・本文・送信者名が含まれます。気になる場合は共有先を自分宛てにしてください。
3. 「ログ消去」でログと一覧を空にできます。チェックごとに消してから試すと読みやすくなります。

ログの見どころ:
- `REPLY-ACTION: resultKey=..., label=...` または `REPLY-ACTION: NONE`（条件1）
- `SEND ... SUCCESS` / `SEND ... FAILURE reason=...`（条件2。SUCCESS は「PendingIntent を発火できた」という意味です。実際に届いたかは相手側で確認してください）
- `GROUP-SIGNAL official` / `GROUP-SIGNAL heuristic` / `GROUP-DECISION`（条件3）

## ビルド（開発用メモ）
```
cd ~/workspace/smart-reply/spike && source ~/workspace/dvcam2003/env.sh && eval ~/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle assembleDebug $GFLAGS
```
出力: `app/build/outputs/apk/debug/app-debug.apk`
