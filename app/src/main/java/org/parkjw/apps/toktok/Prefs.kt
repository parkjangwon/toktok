package org.parkjw.apps.toktok

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Plain prefs (button position, toggles) + encrypted prefs (API key, models). */
object Prefs {
    const val KEY_X_RATIO = "btn_x_ratio"
    const val KEY_Y_RATIO = "btn_y_ratio"
    const val KEY_API = "openrouter_api_key"
    const val KEY_STT_MODEL = "stt_model"
    const val KEY_CORR_MODEL = "correction_model"
    const val KEY_BTN_IMAGE = "button_image_path"
    const val KEY_PROVIDER = "preferred_provider"
    const val KEY_SKIP_CORRECTION = "skip_correction"
    const val KEY_STT_URL = "stt_url"
    const val KEY_STT_KEY = "stt_key"
    const val KEY_STT_PROVIDER = "stt_provider"
    const val KEY_CORR_URL = "correction_url"
    const val KEY_CORR_KEY = "correction_key"
    const val KEY_CORR_PROVIDER = "correction_provider"
    const val KEY_FALLBACK_STT_MODEL = "fallback_stt_model"
    const val KEY_FALLBACK_CORR_MODEL = "fallback_correction_model"
    const val KEY_FALLBACK = "fallback_openrouter"
    const val KEY_WORDS = "user_words"
    const val KEY_LAST_TIMING = "last_timing"

    const val DEFAULT_STT_MODEL = "openai/whisper-large-v3"
    const val DEFAULT_CORR_MODEL = "deepseek/deepseek-v4.1-flash"

    private fun plain(c: Context) =
        c.getSharedPreferences("toktok_prefs", Context.MODE_PRIVATE)

    private fun secure(c: Context) = EncryptedSharedPreferences.create(
        c,
        "toktok_secure",
        MasterKey.Builder(c).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun getApiKey(c: Context): String = try {
        secure(c).getString(KEY_API, "") ?: ""
    } catch (_: Exception) {
        ""
    }

    fun setApiKey(c: Context, v: String) {
        try {
            secure(c).edit().putString(KEY_API, v).apply()
        } catch (_: Exception) {
        }
    }

    fun getSttModel(c: Context): String = try {
        secure(c).getString(KEY_STT_MODEL, DEFAULT_STT_MODEL) ?: DEFAULT_STT_MODEL
    } catch (_: Exception) {
        DEFAULT_STT_MODEL
    }

    fun setSttModel(c: Context, v: String) {
        try {
            secure(c).edit().putString(KEY_STT_MODEL, v).apply()
        } catch (_: Exception) {
        }
    }

    fun getCorrModel(c: Context): String = try {
        secure(c).getString(KEY_CORR_MODEL, DEFAULT_CORR_MODEL) ?: DEFAULT_CORR_MODEL
    } catch (_: Exception) {
        DEFAULT_CORR_MODEL
    }

    fun setCorrModel(c: Context, v: String) {
        try {
            secure(c).edit().putString(KEY_CORR_MODEL, v).apply()
        } catch (_: Exception) {
        }
    }

    private fun read(c: Context, key: String, default: String = ""): String = try {
        secure(c).getString(key, default) ?: default
    } catch (_: Exception) {
        default
    }

    private fun write(c: Context, key: String, v: String) {
        try {
            secure(c).edit().putString(key, v).apply()
        } catch (_: Exception) {
        }
    }

    // Blank URL means OpenRouter.
    fun getSttUrl(c: Context) = read(c, KEY_STT_URL)
    fun setSttUrl(c: Context, v: String) = write(c, KEY_STT_URL, v)
    fun getSttKey(c: Context) = read(c, KEY_STT_KEY)
    fun setSttKey(c: Context, v: String) = write(c, KEY_STT_KEY, v)
    fun getCorrUrl(c: Context) = read(c, KEY_CORR_URL)
    fun setCorrUrl(c: Context, v: String) = write(c, KEY_CORR_URL, v)
    fun getCorrKey(c: Context) = read(c, KEY_CORR_KEY)
    fun setCorrKey(c: Context, v: String) = write(c, KEY_CORR_KEY, v)

    // 1.0 had one provider for both steps; it stays the default for each.
    fun getSttProvider(c: Context) = read(c, KEY_STT_PROVIDER, read(c, KEY_PROVIDER))
    fun setSttProvider(c: Context, v: String) = write(c, KEY_STT_PROVIDER, v)
    fun getCorrProvider(c: Context) = read(c, KEY_CORR_PROVIDER, read(c, KEY_PROVIDER))
    fun setCorrProvider(c: Context, v: String) = write(c, KEY_CORR_PROVIDER, v)

    /** Personal dictionary, one word per line (1.2 also allowed commas). */
    fun getWords(c: Context): List<String> = splitWords(read(c, KEY_WORDS))

    fun setWords(c: Context, words: List<String>) = write(c, KEY_WORDS, words.joinToString("\n"))

    fun splitWords(text: String): List<String> =
        text.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun sttEndpoint(c: Context) = endpoint(
        c, getSttUrl(c), getSttKey(c),
        getSttModel(c).ifBlank { DEFAULT_STT_MODEL }, getSttProvider(c)
    )

    fun corrEndpoint(c: Context) = endpoint(
        c, getCorrUrl(c), getCorrKey(c),
        getCorrModel(c).ifBlank { DEFAULT_CORR_MODEL }, getCorrProvider(c)
    )

    /** The OpenRouter key goes to OpenRouter only, never to a custom server. */
    fun endpoint(
        c: Context, url: String, key: String, model: String, provider: String
    ): Endpoint {
        val base = url.ifBlank { Endpoint.OPENROUTER_URL }
        val usedKey = if (Endpoint.isOpenRouterUrl(base)) getApiKey(c) else key
        return Endpoint(base, usedKey, model, provider)
    }

    /** OpenRouter target for when a custom server is down, or null if not allowed. */
    private fun fallbackFor(c: Context, primary: Endpoint, model: String): Endpoint? {
        val key = getApiKey(c)
        if (primary.isOpenRouter || !isFallback(c) || key.isBlank()) return null
        return Endpoint(Endpoint.OPENROUTER_URL, key, model)
    }

    fun sttFallback(c: Context, primary: Endpoint) =
        fallbackFor(c, primary, getFallbackSttModel(c).ifBlank { DEFAULT_STT_MODEL })

    fun corrFallback(c: Context, primary: Endpoint) =
        fallbackFor(c, primary, getFallbackCorrModel(c).ifBlank { DEFAULT_CORR_MODEL })

    // Blank means the default model.
    fun getFallbackSttModel(c: Context) = read(c, KEY_FALLBACK_STT_MODEL)
    fun setFallbackSttModel(c: Context, v: String) = write(c, KEY_FALLBACK_STT_MODEL, v)
    fun getFallbackCorrModel(c: Context) = read(c, KEY_FALLBACK_CORR_MODEL)
    fun setFallbackCorrModel(c: Context, v: String) = write(c, KEY_FALLBACK_CORR_MODEL, v)

    fun isFallback(c: Context) = plain(c).getBoolean(KEY_FALLBACK, false)
    fun setFallback(c: Context, v: Boolean) =
        plain(c).edit().putBoolean(KEY_FALLBACK, v).apply()

    fun getLastTiming(c: Context): Timing? =
        Timing.decode(plain(c).getString(KEY_LAST_TIMING, "") ?: "")

    fun setLastTiming(c: Context, v: Timing) =
        plain(c).edit().putString(KEY_LAST_TIMING, v.encode()).apply()

    fun isSkipCorrection(c: Context): Boolean = try {
        secure(c).getBoolean(KEY_SKIP_CORRECTION, false)
    } catch (_: Exception) {
        false
    }

    fun setSkipCorrection(c: Context, v: Boolean) {
        try {
            secure(c).edit().putBoolean(KEY_SKIP_CORRECTION, v).apply()
        } catch (_: Exception) {
        }
    }

    fun getXRatio(c: Context): Float = plain(c).getFloat(KEY_X_RATIO, 0.85f)
    fun setXRatio(c: Context, v: Float) = plain(c).edit().putFloat(KEY_X_RATIO, v).apply()
    fun getYRatio(c: Context): Float = plain(c).getFloat(KEY_Y_RATIO, 0.7f)
    fun setYRatio(c: Context, v: Float) = plain(c).edit().putFloat(KEY_Y_RATIO, v).apply()

    fun clearPosition(c: Context) {
        plain(c).edit().remove(KEY_X_RATIO).remove(KEY_Y_RATIO).apply()
    }

    fun getButtonImagePath(c: Context): String? =
        plain(c).getString(KEY_BTN_IMAGE, null)

    fun setButtonImagePath(c: Context, path: String?) {
        val e = plain(c).edit()
        if (path == null) e.remove(KEY_BTN_IMAGE) else e.putString(KEY_BTN_IMAGE, path)
        e.apply()
    }
}
