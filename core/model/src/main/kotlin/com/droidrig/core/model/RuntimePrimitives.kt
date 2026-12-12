package com.droidrig.core.model

import kotlinx.coroutines.CoroutineDispatcher

interface AppDispatchers {
    val main: CoroutineDispatcher
    val io: CoroutineDispatcher
    val default: CoroutineDispatcher
}

interface AppClock {
    fun nowEpochMillis(): Long
}
