package com.example.data.repository

import com.example.core.model.AppSettings
import com.example.data.local.SettingsDataStore
import kotlinx.coroutines.flow.Flow

class SettingsRepository(private val dataStore: SettingsDataStore) {
    val settings: Flow<AppSettings> = dataStore.settingsFlow

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.update(transform)
    }
}
