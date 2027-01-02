package io.github.hazymorning.ginko

import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll

class TestApp : GinkoApp() {
    private val scopes = mutableListOf<CoroutineScope>()

    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            this,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        super.onCreate()
        endWithTest(graph.scope)
    }

    /** Android is reset right after a test. What is still at work then fails, and the next test with it. */
    fun endWithTest(scope: CoroutineScope) {
        scopes += scope
    }

    override fun onTerminate() {
        val jobs = scopes.map { it.coroutineContext.job }
        jobs.forEach { it.cancel() }
        runWithClockRunning { jobs.joinAll() }
        super.onTerminate()
    }
}
