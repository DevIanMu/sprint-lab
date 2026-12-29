package com.sprint.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.SavedStateHandle
import com.sprint.core.measurement.ProtocolKey
import com.sprint.core.measurement.TestTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SiteLifecycleTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `duplicate last-used and delete template preserve historical records and frozen snapshots`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        val file = File(tempFolder.newFolder(), "sites.preferences_pb")
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = scope) { file }
        val dao = FakeRecordDao()
        val sprintRepo = SprintRepository(dao)
        val protocol = ProtocolKey(TestTarget.MaxSpeed, 3000, 10000)
        val frozenJson = DraftConfigSnapshotCodec.encode(
            DraftConfigSnapshot(
                siteId = "site-1",
                prepSeconds = 60,
                windowSeconds = 60,
                fps = 60,
                reason = "ManualStop",
                siteName = "原场地名",
                gatesVerified = true,
            ),
        )
        sprintRepo.createDraft(protocol, configSnapshotJson = frozenJson, id = "hist-1")
        sprintRepo.confirm("hist-1", 0L, 1_250_000L, 8.0, configSnapshotJson = frozenJson)

        try {
            val settings = SettingsRepository(dataStore, SavedStateHandle())
            val original = SiteTemplate(id = "site-1", name = "原场地名", updatedAtEpochMs = 10L)
            settings.upsertSiteTemplate(original)
            settings.setSelectedSiteId(original.id)

            settings.markSiteUsed(original.id, timestampEpochMs = 5000L)
            assertEquals(5000L, settings.siteTemplates.first().single().lastUsedAtEpochMs)
            val rebuilt = SettingsRepository(dataStore, SavedStateHandle())
            assertEquals(5000L, rebuilt.siteTemplates.first().single().lastUsedAtEpochMs)

            val copy = settings.duplicateSiteTemplate(original.id, newId = "site-copy", nowEpochMs = 6000L)
            assertEquals("site-copy", copy?.id)
            assertEquals("原场地名 副本", copy?.name)
            assertEquals(0L, copy?.lastUsedAtEpochMs)
            assertEquals(2, settings.siteTemplates.first().size)

            settings.upsertSiteTemplate(original.copy(name = "改名后的场地", distanceMeters = 30.0, updatedAtEpochMs = 7000L))
            assertEquals("改名后的场地", settings.siteTemplates.first().first { it.id == original.id }.name)
            assertEquals("原场地名", DraftConfigSnapshotCodec.decode(sprintRepo.byId("hist-1")!!.configSnapshotJson)?.siteName)

            settings.deleteSiteTemplate(original.id)
            val remaining = settings.siteTemplates.first()
            assertEquals(listOf("site-copy"), remaining.map { it.id })
            assertNull(settings.selectedSiteId.first())

            val historical = sprintRepo.byId("hist-1")!!
            assertEquals(RecordStatus.CONFIRMED, historical.status)
            assertEquals(frozenJson, historical.configSnapshotJson)
            assertEquals("原场地名", DraftConfigSnapshotCodec.decode(historical.configSnapshotJson)?.siteName)
            assertEquals(8.0, historical.speedMps)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `site codec reads legacy 24 field rows and roundtrips last used`() {
        val legacyRaw = SiteTemplateCodec.encodeList(
            listOf(SiteTemplate(id = "s", name = "n", updatedAtEpochMs = 7L, lastUsedAtEpochMs = 99L)),
        )
        val fields = legacyRaw.split('\t')
        assertEquals(25, fields.size)
        val legacyDecoded = SiteTemplateCodec.decodeList(fields.dropLast(1).joinToString("\t")).single()
        assertEquals(0L, legacyDecoded.lastUsedAtEpochMs)
        assertEquals("s", legacyDecoded.id)

        val roundtrip = SiteTemplateCodec.decodeList(SiteTemplateCodec.encodeList(listOf(SiteTemplate(id = "s", name = "n", lastUsedAtEpochMs = 99L)))).single()
        assertEquals(99L, roundtrip.lastUsedAtEpochMs)
        assertNotEquals(0L, roundtrip.lastUsedAtEpochMs)
        assertTrue(SiteTemplateCodec.decodeList(null).isEmpty())
    }
}
