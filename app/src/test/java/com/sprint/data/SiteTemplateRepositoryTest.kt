package com.sprint.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.SavedStateHandle
import com.sprint.core.measurement.TimingConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SiteTemplateRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `site templates and selected site persist via SettingsRepository`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        val file = File(tempFolder.newFolder(), "site_templates.preferences_pb")
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = scope) { file }
        try {
            val repo = SettingsRepository(dataStore, SavedStateHandle())
            val template = SiteTemplate(
                id = "track-a",
                name = "田径场直道",
                prepSeconds = 50,
                windowSeconds = 80,
            )
            repo.upsertSiteTemplate(template)
            repo.setSelectedSiteId(template.id)
            repo.setSiteConfig(template.id, TimingConfig(template.prepSeconds, template.windowSeconds))

            val rebuilt = SettingsRepository(dataStore, SavedStateHandle())
            assertEquals(listOf(template), rebuilt.siteTemplates.first())
            assertEquals("track-a", rebuilt.selectedSiteId.first())
            assertEquals(50, rebuilt.effectiveConfig("track-a").first().prepSeconds)

            rebuilt.upsertSiteTemplate(template.copy(prepSeconds = 40))
            assertEquals(1, rebuilt.siteTemplates.first().size)
            assertEquals(40, rebuilt.siteTemplates.first().first().prepSeconds)
        } finally {
            scope.cancel()
        }
    }
}
