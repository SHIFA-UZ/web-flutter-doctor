package shifa.doctor.data.api

import shifa.doctor.data.model.ApiException
import shifa.doctor.utils.currentInstant
import kotlin.random.Random

/** The header every money write carries (backend `IdempotencyFilter`: 8 to 128 of `A-Z a-z 0-9 _ -`, kept 24 h). */
const val IDEMPOTENCY_HEADER = "Idempotency-Key"

/** A new key: the time in hex, then 32 random hex characters. */
fun newIdempotencyKey(): String =
    currentInstant().toEpochMilliseconds().toString(16) + "-" +
        List(2) { Random.nextLong().toULong().toString(16).padStart(16, '0') }.joinToString("")

/**
 * The key of one money action (one open sheet, one tapped menu row): made at the first send, the same for every
 * retry, dropped by [done] when the action succeeded, was refused for sure, or was closed.
 */
class IdempotencyKeys {
    private var key: String? = null

    fun current(): String = key ?: newIdempotencyKey().also { key = it }

    fun done() {
        key = null
    }
}

/**
 * True when the server may have saved the write although the call failed: no answer, a timeout, a 5xx, or the
 * filter's "still running" / "key used with another body". Only a plain 4xx says for sure that nothing was written.
 */
val Throwable.maybeSaved: Boolean
    get() =
        this !is ApiException || status !in 400..499 || status == 408 ||
            code == "IDEMPOTENCY_IN_PROGRESS" || code == "IDEMPOTENCY_KEY_REUSED"
