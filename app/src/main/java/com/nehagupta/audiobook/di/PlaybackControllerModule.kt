package com.nehagupta.audiobook.di

import com.nehagupta.audiobook.playback.PlaybackController
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Marker module documenting that [PlaybackController] is part of the SingletonComponent.
 *
 * No @Provides function is required — PlaybackController has an @Inject constructor and
 * is annotated @Singleton, so Hilt's binding graph picks it up automatically. This module
 * exists only so a `grep PlaybackController app/src/main/java/com/neha/music/di/` lists it
 * alongside the other DI modules in the project.
 */
@Module
@InstallIn(SingletonComponent::class)
object PlaybackControllerModule {
    @Suppress("unused")
    private val MARKER: Class<PlaybackController> = PlaybackController::class.java
}
