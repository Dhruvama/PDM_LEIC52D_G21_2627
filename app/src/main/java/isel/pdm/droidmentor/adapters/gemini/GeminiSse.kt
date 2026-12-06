package isel.pdm.droidmentor.adapters.gemini

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readLine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

// Reading of Server-Sent Events (SSE), the format of Gemini's streamGenerateContent responses
// when asked with `alt=sse`:
//
//   data: {"candidates": [ ... "parts": [{"text": "A View"}] ... ]}
//
//   data: {"candidates": [ ... "parts": [{"text": "Model holds"}] ... ]}
//
// Each event is a group of lines ended by an empty line. Only its `data` lines are used: Gemini
// sends no other fields. Lines starting with ':' are comments (e.g. keep-alives).

/** Prefix of the lines of an event that carry its data. */
private const val SSE_DATA_PREFIX = "data:"

/**
 * The data of each event of this channel, in order, until it is closed.
 *
 * Assumes Gemini's events: one `data` line each (a whole JSON). Empty lines (the end of an
 * event) and comments are skipped. An event split over several `data` lines would give each
 * line apart, which would then fail to decode as JSON (an UnexpectedServiceException, not a
 * silent error).
 */
internal fun ByteReadChannel.sseData(): Flow<String> = flow {
    while (true) {
        val line = readLine() ?: break
        if (line.startsWith(SSE_DATA_PREFIX)) {
            // A single space after the colon is not part of the data
            emit(line.removePrefix(SSE_DATA_PREFIX).removePrefix(" "))
        }
    }
}
