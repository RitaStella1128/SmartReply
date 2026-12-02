package app.rei.smartreply

import android.content.Context
import android.content.SharedPreferences

/** SharedPreferences "settings". v1.1: group_enabled (default false). */
object AppSettings {
    const val PREFS = "settings"
    const val KEY_GROUP_ENABLED = "group_enabled"
    /** v1.3: tone used by the two sample-generation buttons (default neutral). */
    const val KEY_SAMPLE_TONE = "sample_tone"

    private var prefs: SharedPreferences? = null

    fun init(ctx: Context) { prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    var groupEnabled: Boolean
        get() = prefs?.getBoolean(KEY_GROUP_ENABLED, false) ?: false
        set(v) { prefs?.edit()?.putBoolean(KEY_GROUP_ENABLED, v)?.apply() }

    var sampleTone: String
        get() {
            val raw = prefs?.getString(KEY_SAMPLE_TONE, Prompt.TONE_NEUTRAL)
            // v1.4: legacy 'polite' => 'smart', rewritten once.
            if (raw == Prompt.TONE_LEGACY_POLITE) prefs?.edit()?.putString(KEY_SAMPLE_TONE, Prompt.TONE_SMART)?.apply()
            return Prompt.normTone(raw)
        }
        set(v) { prefs?.edit()?.putString(KEY_SAMPLE_TONE, Prompt.normTone(v))?.apply() }

    /** v1.7: global style prompt. Unset => Prompt.DEFAULT_STYLE_PROMPT; stored blank => Prompt falls back to TONE_BASE. */
    const val KEY_STYLE_PROMPT = "style_prompt"

    var stylePrompt: String
        get() = prefs?.getString(KEY_STYLE_PROMPT, null) ?: Prompt.DEFAULT_STYLE_PROMPT
        set(v) {
            val capped = if (v.length > Prompt.STYLE_PROMPT_MAX) {
                AppLog.line("SETTING style_prompt truncated ${v.length}->${Prompt.STYLE_PROMPT_MAX}")
                v.take(Prompt.STYLE_PROMPT_MAX)
            } else v
            prefs?.edit()?.putString(KEY_STYLE_PROMPT, capped)?.apply()
        }

    /** Raw stored length for logs; 0 when blank (fallback in effect). */
    fun styleLen(): Int = stylePrompt.let { if (it.isBlank()) 0 else it.length }
}
