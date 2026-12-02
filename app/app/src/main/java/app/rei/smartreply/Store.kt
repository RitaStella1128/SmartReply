package app.rei.smartreply

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** SQLite "smartreply.db", raw SQL. All methods are thread-safe via SQLiteDatabase's own locking. */
object Store {
    const val RETENTION_DAYS = 90
    const val RETENTION_MS = RETENTION_DAYS * 24L * 60 * 60 * 1000
    const val MAX_MESSAGES_PER_CONV = 300

    private lateinit var helper: Helper
    private val db: SQLiteDatabase get() = helper.writableDatabase

    fun init(ctx: Context) { helper = Helper(ctx.applicationContext) }

    private class Helper(ctx: Context) : SQLiteOpenHelper(ctx, "smartreply.db", null, 5) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE conversations(conv_key TEXT PRIMARY KEY, title TEXT, category TEXT DEFAULT 'friend', updated_at INTEGER, is_group INTEGER NOT NULL DEFAULT 0, " +
                "last_gen_snapshot_time INTEGER NOT NULL DEFAULT 0, tone TEXT NOT NULL DEFAULT 'neutral')")
            db.execSQL(
                "CREATE TABLE messages(id INTEGER PRIMARY KEY AUTOINCREMENT, conv_key TEXT, sender TEXT, is_mine INTEGER, " +
                    "body TEXT, msg_time INTEGER, is_reaction INTEGER NOT NULL DEFAULT 0, UNIQUE(conv_key,sender,body,msg_time))"
            )
            db.execSQL("CREATE INDEX idx_messages_conv_time ON messages(conv_key, msg_time)")
            db.execSQL(
                "CREATE TABLE generations(id INTEGER PRIMARY KEY AUTOINCREMENT, conv_key TEXT, snapshot_time INTEGER, " +
                    "snapshot_body TEXT, candidates TEXT, created_at INTEGER)"
            )
            db.execSQL("CREATE TABLE sent_log(id INTEGER PRIMARY KEY AUTOINCREMENT, conv_key TEXT, body TEXT, sent_at INTEGER)")
            db.execSQL("CREATE TABLE events(id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT, conv_key TEXT, created_at INTEGER)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // v1 -> v2 (1.1-group): existing rows are all 1:1 => default 0.
            if (oldVersion < 2) db.execSQL("ALTER TABLE conversations ADD COLUMN is_group INTEGER NOT NULL DEFAULT 0")
            // v2 -> v3 (1.2-reaction): existing rows treated as talk; baseline 0 => first fire behaves as before.
            if (oldVersion < 3) {
                db.execSQL("ALTER TABLE messages ADD COLUMN is_reaction INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN last_gen_snapshot_time INTEGER NOT NULL DEFAULT 0")
            }
            // v3 -> v4 (1.3-tone): per-conversation tone set by the user; existing rows => neutral.
            if (oldVersion < 4) db.execSQL("ALTER TABLE conversations ADD COLUMN tone TEXT NOT NULL DEFAULT 'neutral'")
            // v4 -> v5 (1.4-smart): tone key 'polite' renamed to 'smart'.
            if (oldVersion < 5) db.execSQL("UPDATE conversations SET tone='smart' WHERE tone='polite'")
        }
    }

    // ---------- types
    data class ConvRow(
        val convKey: String, val title: String, val category: String, val updatedAt: Long,
        val messageCount: Int, val lastCandidates: List<String>, val isGroup: Boolean,
    )

    /** sender: real sender name (group prompt context only); null when unknown/1:1 path. */
    data class HistMsg(val isMine: Boolean, val body: String, val time: Long, val sender: String? = null)

    data class Generation(
        val id: Long, val convKey: String, val snapshot: Snapshot, val candidates: List<String>, val createdAt: Long,
    )

    // ---------- ingest
    /** INSERT OR IGNORE all messages of an eligible notification. Returns number of new rows. */
    fun ingest(p: Parsed): Int {
        val key = p.convKey ?: return 0
        val now = System.currentTimeMillis()
        var added = 0
        db.beginTransaction()
        try {
            upsertConversation(key, p.displayTitle ?: key, p.isGroup, now)
            for (m in p.allMessages) {
                val mine = p.isMine(m)
                val sender = if (mine) (p.selfName ?: "self") else (m.sender ?: "")
                val reaction = ReactionClassifier.isReaction(m.text)
                val media = !reaction && MediaClassifier.isMediaOnly(m)
                // v1.6: is_reaction column now means "non-talk" (reaction OR media-only).
                if (insertMessage(key, sender, mine, m.text ?: "", m.time, nonTalk = reaction || media)) {
                    added++
                    if (reaction) AppLog.line("REACTION body=${ReactionClassifier.trunc(m.text)}")
                    if (media) AppLog.line("MEDIA body=${ReactionClassifier.trunc(m.text, 50)} hasMedia=${m.hasMedia}")
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return added
    }

    private fun upsertConversation(key: String, title: String, isGroup: Boolean, now: Long) {
        // New group conversations also default to 'friend'.
        db.execSQL(
            "INSERT OR IGNORE INTO conversations(conv_key,title,category,updated_at,is_group) VALUES(?,?,'friend',?,?)",
            arrayOf(key, title, now, if (isGroup) 1 else 0)
        )
        db.execSQL("UPDATE conversations SET title=?, updated_at=? WHERE conv_key=?", arrayOf(title, now, key))
    }

    fun insertMessage(
        key: String, sender: String, mine: Boolean, body: String, time: Long,
        nonTalk: Boolean = ReactionClassifier.isReaction(body) || MediaClassifier.isPlaceholder(body),
    ): Boolean {
        val cv = ContentValues().apply {
            put("conv_key", key); put("sender", sender); put("is_mine", if (mine) 1 else 0)
            put("body", body); put("msg_time", time); put("is_reaction", if (nonTalk) 1 else 0)
        }
        val inserted = db.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_IGNORE) != -1L
        // Baseline reset after the user speaks: only talk after this own message can trigger generation.
        if (mine) advanceGenBaseline(key, time)
        return inserted
    }

    /** last_gen_snapshot_time = max(current, time). */
    fun advanceGenBaseline(key: String, time: Long) {
        db.execSQL(
            "UPDATE conversations SET last_gen_snapshot_time=? WHERE conv_key=? AND last_gen_snapshot_time < ?",
            arrayOf(time, key, time)
        )
    }

    /** Delete messages older than 90 days, then keep newest 300 per conversation. */
    fun retention() {
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        db.delete("messages", "msg_time < ?", arrayOf(cutoff.toString()))
        val keys = mutableListOf<String>()
        db.rawQuery("SELECT conv_key FROM messages GROUP BY conv_key HAVING COUNT(*) > ?", arrayOf(MAX_MESSAGES_PER_CONV.toString())).use { c ->
            while (c.moveToNext()) keys += c.getString(0)
        }
        for (k in keys) {
            db.execSQL(
                "DELETE FROM messages WHERE conv_key=? AND id NOT IN " +
                    "(SELECT id FROM messages WHERE conv_key=? ORDER BY msg_time DESC, id DESC LIMIT $MAX_MESSAGES_PER_CONV)",
                arrayOf(k, k)
            )
        }
    }

    // ---------- reads
    fun newestIncoming(key: String): Snapshot? =
        db.rawQuery(
            "SELECT msg_time, body FROM messages WHERE conv_key=? AND is_mine=0 ORDER BY msg_time DESC, id DESC LIMIT 1", arrayOf(key)
        ).use { c -> if (c.moveToFirst()) Snapshot(c.getLong(0), c.getString(1)) else null }

    /** v1.2 gate: newest incoming TALK (is_reaction=0, i.e. not non-talk) newer than last_gen_snapshot_time; null => no new talk. */
    fun newestNewTalk(key: String): Snapshot? =
        db.rawQuery(
            "SELECT m.msg_time, m.body FROM messages m WHERE m.conv_key=? AND m.is_mine=0 AND m.is_reaction=0 " +
                "AND m.msg_time > COALESCE((SELECT c.last_gen_snapshot_time FROM conversations c WHERE c.conv_key=m.conv_key), 0) " +
                "ORDER BY m.msg_time DESC, m.id DESC LIMIT 1", arrayOf(key)
        ).use { c -> if (c.moveToFirst()) Snapshot(c.getLong(0), c.getString(1)) else null }

    /** Newest incoming TALK regardless of baseline (manual trigger / staleness check). */
    fun newestIncomingTalk(key: String): Snapshot? =
        db.rawQuery(
            "SELECT msg_time, body FROM messages WHERE conv_key=? AND is_mine=0 AND is_reaction=0 ORDER BY msg_time DESC, id DESC LIMIT 1", arrayOf(key)
        ).use { c -> if (c.moveToFirst()) Snapshot(c.getLong(0), c.getString(1)) else null }

    /** Newest [limit] TALK messages (non-talk: reactions + media-only excluded), returned oldest -> newest. */
    fun history(key: String, limit: Int): List<HistMsg> {
        val out = mutableListOf<HistMsg>()
        db.rawQuery(
            "SELECT is_mine, body, msg_time, sender FROM messages WHERE conv_key=? AND is_reaction=0 ORDER BY msg_time DESC, id DESC LIMIT $limit", arrayOf(key)
        ).use { c -> while (c.moveToNext()) out += HistMsg(c.getInt(0) == 1, c.getString(1), c.getLong(2), c.getString(3)) }
        return out.asReversed()
    }

    fun recentSent(key: String, limit: Int): List<String> {
        val out = mutableListOf<String>()
        db.rawQuery("SELECT body FROM sent_log WHERE conv_key=? ORDER BY sent_at DESC, id DESC LIMIT $limit", arrayOf(key))
            .use { c -> while (c.moveToNext()) out += c.getString(0) }
        return out
    }

    fun isGroup(key: String): Boolean =
        db.rawQuery("SELECT is_group FROM conversations WHERE conv_key=?", arrayOf(key))
            .use { c -> c.moveToFirst() && c.getInt(0) == 1 }

    // ---------- v1.3 tone
    data class ToneRow(val convKey: String, val title: String, val isGroup: Boolean, val tone: String)

    /** Stored tone for the conversation; unknown conversation / invalid value => 'neutral'. */
    fun getTone(key: String): String =
        db.rawQuery("SELECT tone FROM conversations WHERE conv_key=?", arrayOf(key))
            .use { c -> Prompt.normTone(if (c.moveToFirst()) c.getString(0) else null) }

    fun setTone(key: String, tone: String) {
        db.execSQL("UPDATE conversations SET tone=? WHERE conv_key=?", arrayOf(Prompt.normTone(tone), key))
    }

    fun listConversationsForUi(): List<ToneRow> {
        val out = mutableListOf<ToneRow>()
        db.rawQuery("SELECT conv_key, title, is_group, tone FROM conversations ORDER BY updated_at DESC", null).use { c ->
            while (c.moveToNext()) out += ToneRow(c.getString(0), c.getString(1) ?: c.getString(0), c.getInt(2) == 1, Prompt.normTone(c.getString(3)))
        }
        return out
    }

    fun conversations(): List<ConvRow> {
        val out = mutableListOf<ConvRow>()
        db.rawQuery(
            "SELECT c.conv_key, c.title, c.category, c.updated_at, c.is_group, " +
                "(SELECT COUNT(*) FROM messages m WHERE m.conv_key=c.conv_key), " +
                "(SELECT g.candidates FROM generations g WHERE g.conv_key=c.conv_key ORDER BY g.id DESC LIMIT 1) " +
                "FROM conversations c ORDER BY c.updated_at DESC", null
        ).use { c ->
            while (c.moveToNext()) {
                out += ConvRow(
                    c.getString(0), c.getString(1) ?: c.getString(0), c.getString(2) ?: "friend", c.getLong(3),
                    c.getInt(5), c.getString(6)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList(),
                    c.getInt(4) == 1,
                )
            }
        }
        return out
    }

    // ---------- generations / logs
    fun insertGeneration(key: String, snap: Snapshot, candidates: List<String>): Long {
        val cv = ContentValues().apply {
            put("conv_key", key); put("snapshot_time", snap.time); put("snapshot_body", snap.body)
            put("candidates", candidates.joinToString("\n")); put("created_at", System.currentTimeMillis())
        }
        return db.insert("generations", null, cv)
    }

    fun generation(id: Long): Generation? =
        db.rawQuery("SELECT id, conv_key, snapshot_time, snapshot_body, candidates, created_at FROM generations WHERE id=?", arrayOf(id.toString()))
            .use { c ->
                if (!c.moveToFirst()) null
                else Generation(c.getLong(0), c.getString(1), Snapshot(c.getLong(2), c.getString(3)), c.getString(4).split('\n'), c.getLong(5))
            }

    fun insertSent(key: String, body: String) {
        val cv = ContentValues().apply { put("conv_key", key); put("body", body); put("sent_at", System.currentTimeMillis()) }
        db.insert("sent_log", null, cv)
    }

    fun event(type: String, key: String?) {
        val cv = ContentValues().apply { put("type", type); put("conv_key", key); put("created_at", System.currentTimeMillis()) }
        db.insert("events", null, cv)
    }

    fun eventCounts(): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        db.rawQuery("SELECT type, COUNT(*) FROM events GROUP BY type", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = c.getInt(1)
        }
        return out
    }

    fun clearAll() {
        db.beginTransaction()
        try {
            for (t in listOf("conversations", "messages", "generations", "sent_log", "events")) db.delete(t, null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
