package io.github.hazymorning.ginko

import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper

/**
 * The app for Robolectric tests (robolectric.properties), which starts no app startup providers:
 * WorkManager is set up first, running work at once, before the app schedules any.
 */
class TestApp : GinkoApp() {
    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            this,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        super.onCreate()
    }
}
