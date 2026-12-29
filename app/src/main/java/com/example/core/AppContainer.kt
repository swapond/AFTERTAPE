package com.example.core

import android.content.Context
import com.example.core.media.ExportManager
import com.example.core.util.HapticManager
import com.example.core.util.PerformanceManager
import com.example.core.util.ShutterSoundPlayer
import com.example.core.util.ThermalMonitor
import com.example.data.local.AftertapeDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.repository.MediaRepository
import com.example.data.repository.PresetRepository
import com.example.data.repository.SettingsRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database = AftertapeDatabase.getInstance(appContext)
    private val settingsDataStore = SettingsDataStore(appContext)

    val presetRepository = PresetRepository(database.aftertapeDao())
    val mediaRepository = MediaRepository(appContext, database.aftertapeDao())
    val settingsRepository = SettingsRepository(settingsDataStore)
    val exportManager = ExportManager(appContext, mediaRepository)
    val hapticManager = HapticManager(appContext)
    val shutterSoundPlayer = ShutterSoundPlayer()
    val performanceManager = PerformanceManager(appContext)
    val thermalMonitor = ThermalMonitor(appContext, performanceManager)
}
