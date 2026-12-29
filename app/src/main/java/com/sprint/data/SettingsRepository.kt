package com.sprint.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.SavedStateHandle
import com.sprint.core.measurement.TimingConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

private val Context.sprintSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sprint_settings",
)

class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
    private val savedStateHandle: SavedStateHandle,
) {
    constructor(context: Context, savedStateHandle: SavedStateHandle) : this(
        context.applicationContext.sprintSettingsDataStore,
        savedStateHandle,
    )

    val globalConfig: Flow<TimingConfig> = dataStore.data.map { prefs ->
        decode(prefs[GLOBAL_CONFIG_KEY]) ?: TimingConfig()
    }

    val sessionConfig: Flow<TimingConfig?> = savedStateHandle
        .getStateFlow<String?>(SESSION_CONFIG_KEY, null)
        .map(::decode)

    suspend fun setGlobalConfig(config: TimingConfig) {
        dataStore.edit { prefs -> prefs[GLOBAL_CONFIG_KEY] = encode(config) }
    }

    fun siteConfig(siteId: String): Flow<TimingConfig> = dataStore.data.map { prefs ->
        decode(prefs[siteConfigKey(siteId)])
            ?: decode(prefs[GLOBAL_CONFIG_KEY])
            ?: TimingConfig()
    }

    suspend fun setSiteConfig(siteId: String, config: TimingConfig) {
        val key = siteConfigKey(siteId)
        dataStore.edit { prefs -> prefs[key] = encode(config) }
    }

    fun setSessionConfig(config: TimingConfig) {
        savedStateHandle[SESSION_CONFIG_KEY] = encode(config)
    }

    fun clearSessionConfig() {
        savedStateHandle[SESSION_CONFIG_KEY] = null
    }

    fun effectiveConfig(siteId: String): Flow<TimingConfig> =
        combine(sessionConfig, siteConfig(siteId)) { session, site -> session ?: site }

    val siteTemplates: Flow<List<SiteTemplate>> = dataStore.data.map { prefs ->
        SiteTemplateCodec.decodeList(prefs[SITE_TEMPLATES_KEY])
    }

    val selectedSiteId: Flow<String?> = dataStore.data.map { prefs -> prefs[SELECTED_SITE_KEY] }

    suspend fun upsertSiteTemplate(template: SiteTemplate) {
        dataStore.edit { prefs ->
            val current = SiteTemplateCodec.decodeList(prefs[SITE_TEMPLATES_KEY])
                .filterNot { it.id == template.id }
            prefs[SITE_TEMPLATES_KEY] = SiteTemplateCodec.encodeList(current + template)
        }
    }

    suspend fun deleteSiteTemplate(siteId: String) {
        dataStore.edit { prefs ->
            val remaining = SiteTemplateCodec.decodeList(prefs[SITE_TEMPLATES_KEY])
                .filterNot { it.id == siteId }
            prefs[SITE_TEMPLATES_KEY] = SiteTemplateCodec.encodeList(remaining)
            if (prefs[SELECTED_SITE_KEY] == siteId) prefs.remove(SELECTED_SITE_KEY)
        }
    }

    suspend fun setSelectedSiteId(siteId: String) {
        dataStore.edit { prefs -> prefs[SELECTED_SITE_KEY] = siteId }
    }

    suspend fun markSiteUsed(siteId: String, timestampEpochMs: Long = System.currentTimeMillis()) {
        dataStore.edit { prefs ->
            val updated = SiteTemplateCodec.decodeList(prefs[SITE_TEMPLATES_KEY]).map { template ->
                if (template.id == siteId) template.copy(lastUsedAtEpochMs = timestampEpochMs) else template
            }
            prefs[SITE_TEMPLATES_KEY] = SiteTemplateCodec.encodeList(updated)
        }
    }

    suspend fun duplicateSiteTemplate(
        siteId: String,
        newId: String = java.util.UUID.randomUUID().toString(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): SiteTemplate? {
        var copy: SiteTemplate? = null
        dataStore.edit { prefs ->
            val current = SiteTemplateCodec.decodeList(prefs[SITE_TEMPLATES_KEY])
            val source = current.firstOrNull { it.id == siteId } ?: return@edit
            val duplicated = source.copy(
                id = newId,
                name = "${source.name} 副本",
                updatedAtEpochMs = nowEpochMs,
                lastUsedAtEpochMs = 0L,
            )
            copy = duplicated
            prefs[SITE_TEMPLATES_KEY] = SiteTemplateCodec.encodeList(current + duplicated)
        }
        return copy
    }

    private fun siteConfigKey(siteId: String): Preferences.Key<String> {
        require(siteId.isNotBlank()) { "siteId must not be blank" }
        return stringPreferencesKey("site_config_$siteId")
    }

    private fun encode(config: TimingConfig): String = "${config.prepSeconds}:${config.windowSeconds}"

    private fun decode(raw: String?): TimingConfig? {
        val parts = raw?.split(':') ?: return null
        if (parts.size != 2) return null
        val prep = parts[0].toIntOrNull() ?: return null
        val window = parts[1].toIntOrNull() ?: return null
        return runCatching { TimingConfig(prep, window) }.getOrNull()
    }

    private companion object {
        val GLOBAL_CONFIG_KEY = stringPreferencesKey("global_timing_config")
        val SITE_TEMPLATES_KEY = stringPreferencesKey("site_templates_v1")
        val SELECTED_SITE_KEY = stringPreferencesKey("selected_site_id")
        const val SESSION_CONFIG_KEY = "session_timing_config"
    }
}
