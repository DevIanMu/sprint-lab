package com.sprint.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import com.sprint.data.SettingsRepository
import com.sprint.data.SprintDatabase
import com.sprint.data.SprintRepository
import com.sprint.data.VideoStore

class SprintAppViewModel(application: Application) : AndroidViewModel(application) {
    private val database = SprintDatabase.create(application)
    val settingsRepo = SettingsRepository(application, SavedStateHandle())
    val sprintRepo = SprintRepository(database)
    val videoStore = VideoStore(application)

    override fun onCleared() {
        runCatching { database.close() }
        super.onCleared()
    }
}
