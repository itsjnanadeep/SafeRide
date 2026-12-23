package com.example.saferide.data.repository

import android.content.Context
import com.example.saferide.data.model.SpeechRatePreset
import com.example.saferide.data.model.VoiceAlertPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stores rider voice-alert settings locally on device.
 */
interface VoiceAlertPreferencesRepository {
    val preferences: StateFlow<VoiceAlertPreferences>
    fun setVoiceAlertsEnabled(enabled: Boolean)
    fun setSpeechRatePreset(preset: SpeechRatePreset)
}

class SharedPreferencesVoiceAlertRepository(
    context: Context
) : VoiceAlertPreferencesRepository {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _preferences = MutableStateFlow(readStoredPreferences())
    override val preferences: StateFlow<VoiceAlertPreferences> = _preferences.asStateFlow()

    override fun setVoiceAlertsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VOICE_ALERTS_ENABLED, enabled).apply()
        _preferences.value = _preferences.value.copy(voiceAlertsEnabled = enabled)
    }

    override fun setSpeechRatePreset(preset: SpeechRatePreset) {
        prefs.edit().putString(KEY_SPEECH_RATE_PRESET, preset.name).apply()
        _preferences.value = _preferences.value.copy(speechRatePreset = preset)
    }

    private fun readStoredPreferences(): VoiceAlertPreferences {
        val enabled = prefs.getBoolean(KEY_VOICE_ALERTS_ENABLED, true)
        val ratePreset = SpeechRatePreset.fromStoredName(
            prefs.getString(KEY_SPEECH_RATE_PRESET, SpeechRatePreset.NORMAL.name)
        )
        return VoiceAlertPreferences(
            voiceAlertsEnabled = enabled,
            speechRatePreset = ratePreset
        )
    }

    companion object {
        private const val PREFS_NAME = "saferide_voice_alert_prefs"
        private const val KEY_VOICE_ALERTS_ENABLED = "voice_alerts_enabled"
        private const val KEY_SPEECH_RATE_PRESET = "voice_speech_rate_preset"
    }
}

class InMemoryVoiceAlertPreferencesRepository(
    initialPreferences: VoiceAlertPreferences = VoiceAlertPreferences()
) : VoiceAlertPreferencesRepository {

    private val _preferences = MutableStateFlow(initialPreferences)
    override val preferences: StateFlow<VoiceAlertPreferences> = _preferences.asStateFlow()

    override fun setVoiceAlertsEnabled(enabled: Boolean) {
        _preferences.value = _preferences.value.copy(voiceAlertsEnabled = enabled)
    }

    override fun setSpeechRatePreset(preset: SpeechRatePreset) {
        _preferences.value = _preferences.value.copy(speechRatePreset = preset)
    }
}
