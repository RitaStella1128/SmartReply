package app.rei.smartreply

import java.util.Locale

/**
 * v1.6: a message is MEDIA-NON-TALK if
 *  1. it has a media attachment (dataUri/dataMimeType) AND its body is blank/null, or
 *  2. its trimmed body EXACTLY equals (case-insensitive) a media placeholder string (whole body, never substring).
 * Media WITH any other real text (caption) is talk.
 */
object MediaClassifier {
    val PLACEHOLDERS: Set<String> = listOf(
        "Sent a picture", "Sent an image", "Sent a photo", "Sent a sticker", "Sent a video",
        "Sent a file", "Sent a voice message", "Sent an audio message",
        "写真を送信しました", "画像を送信しました", "スタンプを送信しました", "動画を送信しました", "ファイルを送信しました",
    ).map { it.lowercase(Locale.ROOT) }.toSet()

    fun isPlaceholder(body: String?): Boolean {
        val t = body?.trim() ?: return false
        return t.isNotEmpty() && t.lowercase(Locale.ROOT) in PLACEHOLDERS
    }

    fun isMediaOnly(msg: Msg): Boolean =
        (msg.hasMedia && msg.text.isNullOrBlank()) || isPlaceholder(msg.text)
}
