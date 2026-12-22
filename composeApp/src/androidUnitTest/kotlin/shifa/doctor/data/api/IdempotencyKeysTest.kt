package shifa.doctor.data.api

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import shifa.doctor.data.model.ApiException

class IdempotencyKeysTest {
    @Test
    fun `the key stays the same until done`() {
        val classToTest = IdempotencyKeys()
        val first = classToTest.current()
        assertThat(classToTest.current()).isEqualTo(first)
    }

    @Test
    fun `done gives the next action a new key`() {
        val classToTest = IdempotencyKeys()
        val first = classToTest.current()
        classToTest.done()
        assertThat(classToTest.current()).isNotEqualTo(first)
    }

    @Test
    fun `a key matches the backend's format`() {
        repeat(20) { assertThat(newIdempotencyKey()).matches("[A-Za-z0-9_-]{8,128}") }
    }

    @Test
    fun `no answer, a timeout, a 5xx and the two idempotency codes may have been saved`() {
        listOf(
            ApiException.NetworkError(timeout = false),
            ApiException.NetworkError(timeout = true),
            ApiException.of(500, "INTERNAL", null),
            ApiException.of(504, null, null),
            ApiException.of(408, null, null),
            ApiException.of(409, "IDEMPOTENCY_IN_PROGRESS", null),
            ApiException.of(422, "IDEMPOTENCY_KEY_REUSED", null),
            IllegalStateException("unreadable answer"),
        ).forEach { assertThat(it.maybeSaved).isTrue() }
    }

    @Test
    fun `a 400, a 403, a 404 and a plain 409 were refused for sure`() {
        listOf(
            ApiException.of(400, "VALIDATION_ERROR", null),
            ApiException.of(403, "FORBIDDEN", null),
            ApiException.of(404, "NOT_FOUND", null),
            ApiException.of(409, "PAYMENT_EXCEEDS_OUTSTANDING", null),
        ).forEach { assertThat(it.maybeSaved).isFalse() }
    }

    @Test
    fun `a 429 never ends the action, so a lost answer before it stays unknown and keeps its key`() {
        val limited = ApiException.of(429, "RATE_LIMITED", null)
        assertThat(limited.refusedForSure).isFalse()
        assertThat(limited.unsure(was = true)).isTrue()
        assertThat(limited.unsure(was = false)).isFalse()
        val refused = ApiException.of(400, "VALIDATION_ERROR", null)
        assertThat(refused.refusedForSure).isTrue()
        assertThat(refused.unsure(was = true)).isFalse()
        assertThat(ApiException.NetworkError(timeout = true).unsure(was = false)).isTrue()
    }
}
