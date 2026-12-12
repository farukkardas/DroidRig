package com.droidrig.core.llm

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class SseFrame(
    val event: String? = null,
    val data: String,
)

class SseLineAccumulator {
    private var currentEvent: String? = null
    private val dataLines = mutableListOf<String>()

    fun feedLine(line: String): SseFrame? {
        if (line.isEmpty()) {
            return flush()
        }
        if (line.startsWith(":")) {
            return null
        }
        when {
            line.startsWith("event:") -> {
                currentEvent = line.removePrefix("event:").trim()
            }
            line.startsWith("data:") -> {
                val value = line.removePrefix("data:")
                dataLines.add(if (value.startsWith(" ")) value.substring(1) else value)
            }
        }
        return null
    }

    fun flush(): SseFrame? {
        if (dataLines.isEmpty()) {
            currentEvent = null
            return null
        }
        val frame = SseFrame(
            event = currentEvent,
            data = dataLines.joinToString("\n"),
        )
        currentEvent = null
        dataLines.clear()
        return frame
    }
}

fun ByteReadChannel.readSseFrames(): Flow<SseFrame> = flow {
    val accumulator = SseLineAccumulator()
    while (!isClosedForRead) {
        val line = readUTF8Line() ?: break
        val frame = accumulator.feedLine(line)
        if (frame != null) {
            emit(frame)
        }
    }
    accumulator.flush()?.let { emit(it) }
}
