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

class SettingsRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `global and site configs persist separately and site inherits global when unset`() = runBlocking {
        val fixture = newFixture()
        try {
            val repository = fixture.repository

            assertEquals(TimingConfig(60, 60), repository.globalConfig.first())
            repository.setGlobalConfig(TimingConfig(30, 45))
            assertEquals(TimingConfig(30, 45), repository.globalConfig.first())
            assertEquals(TimingConfig(30, 45), repository.siteConfig("gym-b").first())

            repository.setSiteConfig("gym-a", TimingConfig(20, 90))
            assertEquals(TimingConfig(20, 90), repository.siteConfig("gym-a").first())
            assertEquals(TimingConfig(30, 45), repository.siteConfig("gym-b").first())
            assertEquals(TimingConfig(30, 45), repository.globalConfig.first())

            val rebuilt = SettingsRepository(fixture.dataStore, SavedStateHandle())
            assertEquals(TimingConfig(20, 90), rebuilt.siteConfig("gym-a").first())
        } finally {
            fixture.close()
        }
    }

    @Test
    fun `session config does not modify global or site values`() = runBlocking {
        val fixture = newFixture()
        try {
            val handle = SavedStateHandle()
            val repository = SettingsRepository(fixture.dataStore, handle)
            repository.setGlobalConfig(TimingConfig(60, 70))
            repository.setSiteConfig("gym-a", TimingConfig(40, 80))

            repository.setSessionConfig(TimingConfig(15, 30))

            assertEquals(TimingConfig(15, 30), repository.effectiveConfig("gym-a").first())
            assertEquals(TimingConfig(60, 70), repository.globalConfig.first())
            assertEquals(TimingConfig(40, 80), repository.siteConfig("gym-a").first())

            val rebuiltWithSameHandle = SettingsRepository(fixture.dataStore, handle)
            assertEquals(TimingConfig(15, 30), rebuiltWithSameHandle.effectiveConfig("gym-a").first())

            val freshProcess = SettingsRepository(fixture.dataStore, SavedStateHandle())
            assertEquals(TimingConfig(40, 80), freshProcess.effectiveConfig("gym-a").first())

            repository.clearSessionConfig()
            assertEquals(TimingConfig(40, 80), repository.effectiveConfig("gym-a").first())
            assertEquals(TimingConfig(60, 70), repository.globalConfig.first())
        } finally {
            fixture.close()
        }
    }

    private fun newFixture(): Fixture {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        val file = File(tempFolder.newFolder(), "settings.preferences_pb")
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = scope) { file }
        return Fixture(dataStore, scope)
    }

    private class Fixture(
        val dataStore: DataStore<Preferences>,
        private val scope: CoroutineScope,
    ) {
        val repository = SettingsRepository(dataStore, SavedStateHandle())

        fun close() {
            scope.cancel()
        }
    }
}
