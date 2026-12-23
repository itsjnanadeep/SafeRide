package com.example.saferide.data.repository

import android.content.Context
import com.example.saferide.data.model.CommunityContributionPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stores explicit opt-in consent for contributing anonymous road-condition observations.
 * Contribution MUST default to OFF (`false`) and never re-enable itself automatically.
 */
interface CommunityContributionPreferencesRepository {
    val preferences: StateFlow<CommunityContributionPreferences>
    fun setContributionEnabled(enabled: Boolean)
}

class SharedPreferencesCommunityContributionRepository(
    context: Context
) : CommunityContributionPreferencesRepository {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _preferences = MutableStateFlow(readStored())
    override val preferences: StateFlow<CommunityContributionPreferences> = _preferences.asStateFlow()

    override fun setContributionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONTRIBUTION_ENABLED, enabled).apply()
        _preferences.value = _preferences.value.copy(contributeAnonymousObservations = enabled)
    }

    private fun readStored(): CommunityContributionPreferences {
        return CommunityContributionPreferences(
            contributeAnonymousObservations = prefs.getBoolean(KEY_CONTRIBUTION_ENABLED, false)
        )
    }

    companion object {
        private const val PREFS_NAME = "saferide_community_prefs"
        private const val KEY_CONTRIBUTION_ENABLED = "contribute_anonymous_observations"
    }
}

class InMemoryCommunityContributionPreferencesRepository(
    initialPreferences: CommunityContributionPreferences = CommunityContributionPreferences()
) : CommunityContributionPreferencesRepository {

    private val _preferences = MutableStateFlow(initialPreferences)
    override val preferences: StateFlow<CommunityContributionPreferences> = _preferences.asStateFlow()

    override fun setContributionEnabled(enabled: Boolean) {
        _preferences.value = _preferences.value.copy(contributeAnonymousObservations = enabled)
    }
}
