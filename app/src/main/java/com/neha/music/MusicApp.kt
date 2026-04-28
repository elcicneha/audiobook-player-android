package com.neha.music

import android.app.Application
import com.neha.music.library.ScanOrchestrator
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class MusicApp : Application() {
    @Inject lateinit var scanOrchestrator: ScanOrchestrator

    override fun onCreate() {
        super.onCreate()
        scanOrchestrator.startScanIfConfigured()
    }
}
