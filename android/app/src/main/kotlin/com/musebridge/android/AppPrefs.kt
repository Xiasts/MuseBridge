// Copyright 2026 MuseBridge contributors
// Portions derived from MuseDive for Android (Copyright 2026 notef).
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android

import android.content.Context
import android.os.Build
import com.musebridge.android.core.command.OwnerPolicy
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppLanguage(val key: String) {
    ZH("zh"),
    EN("en");

    companion object {
        fun fromKey(value: String?): AppLanguage = when (value) {
            "zh" -> ZH
            "en" -> EN
            else -> if (Locale.getDefault().language.startsWith("zh")) ZH else EN
        }
    }
}

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(value: String?): ThemeMode = entries.firstOrNull { it.key == value } ?: SYSTEM
    }
}

/** Local user preferences (non-secret; pairing tokens are encrypted in PairingStore). */
class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("musebridge_settings", Context.MODE_PRIVATE)

    @Synchronized
    fun voiceChat(): UUID? {
        val key = "voice_side_chat"
        val saved = prefs.getString(key, null)
        if (saved != null) return runCatching { UUID.fromString(saved) }.getOrNull()
            ?.takeIf { it.version() == 4 && it.variant() == 2 && it.toString() == saved }
        val id = UUID.randomUUID()
        return id.takeIf { prefs.edit().putString(key, id.toString()).commit() }
    }

    private val _themeMode = MutableStateFlow(ThemeMode.fromKey(prefs.getString(THEME_MODE, ThemeMode.SYSTEM.key)))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(THEME_MODE, mode.key).apply()
        _themeMode.value = mode
    }

    private val _language = MutableStateFlow(AppLanguage.fromKey(prefs.getString(LANGUAGE, null)))
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    fun setLanguage(lang: AppLanguage) {
        prefs.edit().putString(LANGUAGE, lang.key).apply()
        _language.value = lang
    }

    private val _displayName = MutableStateFlow(prefs.getString(DISPLAY_NAME, "").orEmpty())
    val displayName: StateFlow<String> = _displayName.asStateFlow()

    fun setDisplayName(name: String) {
        val clean = name.trim().take(40)
        prefs.edit().putString(DISPLAY_NAME, clean).apply()
        _displayName.value = clean
    }

    fun effectiveDisplayName(): String {
        val custom = _displayName.value.trim()
        if (custom.isNotEmpty()) return custom
        val model = Build.MODEL?.trim().orEmpty()
        return if (model.isNotEmpty()) "MuseBridge ($model)" else "MuseBridge Android"
    }

    private val _paymentProtect = MutableStateFlow(prefs.getBoolean(PAYMENT_PROTECT, true))
    val paymentProtect: StateFlow<Boolean> = _paymentProtect.asStateFlow()

    fun setPaymentProtect(enabled: Boolean) {
        prefs.edit().putBoolean(PAYMENT_PROTECT, enabled).apply()
        _paymentProtect.value = enabled
    }

    private val _showFloatingMic = MutableStateFlow(prefs.getBoolean(FLOATING_MIC, true))
    val showFloatingMic: StateFlow<Boolean> = _showFloatingMic.asStateFlow()

    fun setShowFloatingMic(show: Boolean) {
        prefs.edit().putBoolean(FLOATING_MIC, show).apply()
        _showFloatingMic.value = show
    }

    private val _policy = MutableStateFlow(
        OwnerPolicy(prefs.getBoolean(PAUSED, false), prefs.getStringSet(BLOCKED, emptySet()).orEmpty().toSet()),
    )
    val policy: StateFlow<OwnerPolicy> = _policy.asStateFlow()

    private val _agreed = MutableStateFlow(prefs.getBoolean(AGREED, false))
    val agreed: StateFlow<Boolean> = _agreed.asStateFlow()

    var shouldRun: Boolean
        get() = prefs.getBoolean(SHOULD_RUN, false)
        set(value) = prefs.edit().putBoolean(SHOULD_RUN, value).apply()

    fun setPaused(paused: Boolean) {
        prefs.edit().putBoolean(PAUSED, paused).apply()
        _policy.value = _policy.value.copy(paused = paused)
    }

    fun setBlocked(packages: Set<String>) {
        prefs.edit().putStringSet(BLOCKED, packages).apply()
        _policy.value = _policy.value.copy(blockedPackages = packages)
    }

    fun setAgreed(agreed: Boolean) {
        prefs.edit().putBoolean(AGREED, agreed).apply()
        _agreed.value = agreed
    }

    private companion object {
        const val THEME_MODE = "theme_mode"
        const val LANGUAGE = "app_language"
        const val DISPLAY_NAME = "display_name"
        const val PAYMENT_PROTECT = "payment_protect"
        const val FLOATING_MIC = "show_floating_mic"
        const val PAUSED = "paused"
        const val BLOCKED = "blocked_packages"
        const val AGREED = "disclosure_agreed"
        const val SHOULD_RUN = "should_run"
    }
}
