package com.sprint.ui.analysis

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DraftAnalysisRetryRunner(
    private val scope: CoroutineScope,
    private val registrationHook: () -> Unit = {},
) {
    private val serialMutex = Mutex()
    private val lock = Any()
    private var latestRequestId = 0L
    private var currentBodyJob: Job? = null

    fun submit(execute: suspend () -> Unit): Job {
        val requestId: Long
        val previousBody: Job?
        synchronized(lock) {
            latestRequestId += 1
            requestId = latestRequestId
            previousBody = currentBodyJob
            previousBody?.cancel()
        }
        return scope.launch {
            serialMutex.withLock {
                previousBody?.join()
                val bodyJob: Job? = synchronized(lock) {
                    if (requestId != latestRequestId || !isActive) {
                        null
                    } else {
                        val job = scope.launch(start = CoroutineStart.LAZY) { execute() }
                        currentBodyJob = job
                        registrationHook()
                        job.start()
                        job
                    }
                }
                if (bodyJob != null) {
                    try {
                        bodyJob.join()
                    } finally {
                        synchronized(lock) {
                            if (currentBodyJob === bodyJob) currentBodyJob = null
                        }
                    }
                }
            }
        }
    }

    fun cancelAll() {
        synchronized(lock) {
            latestRequestId += 1
            currentBodyJob?.cancel()
        }
    }
}
