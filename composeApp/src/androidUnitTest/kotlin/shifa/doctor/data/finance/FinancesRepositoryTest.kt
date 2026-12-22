@file:Suppress("ktlint:standard:max-line-length") // JSON fixtures

package shifa.doctor.data.finance

import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import shifa.doctor.data.api.createHttpClient
import shifa.doctor.data.documents.UploadFile
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.ConfirmPaymentRequest
import shifa.doctor.data.model.CurrencyTotal
import shifa.doctor.data.model.PaymentDetail
import shifa.doctor.data.model.RefundRequest

class FinancesRepositoryTest {
    // "METHOD path?query body" per call; the Idempotency-Key of each call kept apart.
    private val calls = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val keys = java.util.concurrent.CopyOnWriteArrayList<String?>()
    private var answer: Pair<HttpStatusCode, String> = HttpStatusCode.OK to "{}"
    private val classToTest =
        FinancesRepository {
            createHttpClient(
                { null },
                MockEngine { req ->
                    val body = req.body.toByteArray().decodeToString()
                    val q = req.url.encodedQuery.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()
                    calls += "${req.method.value} ${req.url.encodedPath.removePrefix("/api/")}$q $body".trim()
                    keys += req.headers["Idempotency-Key"]
                    respond(answer.second, answer.first, headersOf(HttpHeaders.ContentType, "application/json"))
                },
            )
        }

    private val approvals =
        """{"content":[{"appointmentId":202,"startAt":"2026-12-22T05:30:00Z","clinicDay":"2026-12-22","bucket":"TODAY","canConfirm":true,"patientId":11,"patientName":"Dilnoza","doctorId":22,"serviceTitle":"Cleaning","priceMinor":30000000,"currency":"UZS"},
        {"appointmentId":"not a number"}],
        "totalElements":7,"last":false,"page":0,"size":50,"counts":{"all":7,"today":2,"upcoming":3,"overdue":2},"count":7,
        "totals":[{"currency":"UZS","count":6,"amountMinor":150000000},{"currency":"USD","count":1,"amountMinor":2000}],
        "groups":[{"bucket":"OVERDUE","clinicDay":null,"count":2,"totals":[{"currency":"UZS","count":2,"amountMinor":45000000}]}],
        "doctors":[{"id":22,"name":"Bobur Aliyev","count":3}],"services":["Cleaning"],
        "confirmedToday":[],"confirmedTodayCount":0,"confirmedTodayTotals":[],"today":"2026-12-22","timeZone":"Asia/Tashkent","truncated":false}"""

    @Test
    fun `approvals sends the filters and reads rows, counts, groups and per-currency totals`() =
        runBlocking {
            answer = HttpStatusCode.OK to approvals
            val a = classToTest.approvals(3, "TODAY", "dil", 22, "Cleaning", 1).getOrThrow()
            assertThat(calls.single())
                .isEqualTo(
                    "GET clinics/3/finance/approvals?filter=TODAY&q=dil&doctorId=22&service=Cleaning&page=1&size=50",
                )
            assertThat(a.rows.single().appointmentId).isEqualTo(202)
            assertThat(a.total).isEqualTo(7L)
            assertThat(a.last).isFalse()
            assertThat(a.counts.overdue).isEqualTo(2L)
            assertThat(
                a.totals,
            ).containsExactly(CurrencyTotal("UZS", 6, 150_000_000), CurrencyTotal("USD", 1, 2000)).inOrder()
            assertThat(a.groups.single().clinicDay).isNull()
            assertThat(a.doctors.single().name).isEqualTo("Bobur Aliyev")
            assertThat(a.services).containsExactly("Cleaning")
            assertThat(a.timeZone).isEqualTo("Asia/Tashkent")
        }

    @Test
    fun `one unreadable approval row is skipped, not the page`() =
        runBlocking {
            answer = HttpStatusCode.OK to approvals
            assertThat(classToTest.approvals(3, "ALL", null, null, null, 0).getOrThrow().rows).hasSize(1)
            assertThat(calls.single()).isEqualTo("GET clinics/3/finance/approvals?filter=ALL&page=0&size=50")
        }

    @Test
    fun `an approvals answer without totals or groups reads as empty lists`() =
        runBlocking {
            answer = HttpStatusCode.OK to """{"content":[],"totals":"broken"}"""
            val a = classToTest.approvals(3, "ALL", null, null, null, 0).getOrThrow()
            assertThat(a.totals).isEmpty()
            assertThat(a.groups).isEmpty()
            assertThat(a.confirmedTodayTotals).isEmpty()
            assertThat(a.truncated).isFalse()
        }

    @Test
    fun `a page without content is a failure, not a crash`() =
        runBlocking {
            answer = HttpStatusCode.OK to "{}"
            assertThat(classToTest.approvals(3, "ALL", null, null, null, 0).exceptionOrNull())
                .isInstanceOf(ApiException.ServerError::class.java)
            assertThat(
                classToTest.history(3, null, null, null, null, "all", "paidAt", "desc", 0, 12).isFailure,
            ).isTrue()
        }

    @Test
    fun `the count is 0 when the route is missing`() =
        runBlocking {
            answer = HttpStatusCode.NotFound to """{"status":404,"code":"NOT_FOUND"}"""
            assertThat(classToTest.approvalsCount(3).getOrThrow()).isEqualTo(0L)
        }

    @Test
    fun `the count fails on a server error`() =
        runBlocking {
            answer = HttpStatusCode.InternalServerError to "{}"
            assertThat(classToTest.approvalsCount(3).isFailure).isTrue()
        }

    @Test
    fun `the approvals count and the counts of the approvals answer are read as Long`() =
        runBlocking {
            answer = HttpStatusCode.OK to """{"count":5000000000,"totals":[],"truncated":true}"""
            assertThat(classToTest.approvalsCount(3).getOrThrow()).isEqualTo(5_000_000_000L)
            answer = HttpStatusCode.OK to """{"content":[],"counts":{"all":5000000000},"confirmedTodayCount":5000000000}"""
            val a = classToTest.approvals(3, "ALL", null, null, null, 0).getOrThrow()
            assertThat(a.counts.all).isEqualTo(5_000_000_000L)
            assertThat(a.confirmedTodayCount).isEqualTo(5_000_000_000L)
        }

    @Test
    fun `confirm sends the key header and a JSON body with the service key unchanged`() =
        runBlocking {
            answer = HttpStatusCode.OK to """{"paymentRef":"PAY-131","paidAt":"2026-12-22T06:00:00Z","paymentId":9}"""
            val done =
                classToTest.confirmPayment(
                    3,
                    202,
                    ConfirmPaymentRequest(30_000_000, "CASH", "UZS", serviceKey = "doctor:22:service:3"),
                    "key-12345678",
                ).getOrThrow()
            assertThat(done.paymentRef).isEqualTo("PAY-131")
            assertThat(calls.single()).isEqualTo(
                """POST clinics/3/finance/appointments/202/confirm-payment {"amountMinor":30000000,"method":"CASH","currency":"UZS","serviceKey":"doctor:22:service:3"}""",
            )
            assertThat(keys.single()).isEqualTo("key-12345678")
        }

    @Test
    fun `refund sends the key header and no currency`() =
        runBlocking {
            answer = HttpStatusCode.Created to """{"refundId":311,"paymentRef":"PAY-12","refundableMinor":0}"""
            assertThat(
                classToTest.refund(3, "PAY-12", RefundRequest(5_000, "CLINIC", "OVERCHARGE"), "key-abcdefgh").isSuccess,
            ).isTrue()
            assertThat(calls.single()).isEqualTo(
                """POST clinics/3/finance/payment-history/PAY-12/refunds {"amountMinor":5000,"route":"CLINIC","reasonCode":"OVERCHARGE"}""",
            )
            assertThat(keys.single()).isEqualTo("key-abcdefgh")
        }

    @Test
    fun `a 409 already confirmed stays a failure and carries its payment reference, or null when the body has none`() =
        runBlocking {
            answer = HttpStatusCode.Conflict to """{"status":409,"code":"PAYMENT_ALREADY_CONFIRMED","paymentChannel":"CLINIC","paymentRef":"PAY-77"}"""
            val e =
                classToTest.confirmPayment(
                    3,
                    202,
                    ConfirmPaymentRequest(1, "CASH"),
                    "key-12345678",
                ).exceptionOrNull()
            assertThat(e).isInstanceOf(ApiException.Conflict::class.java)
            assertThat((e as ApiException).paymentRef).isEqualTo("PAY-77")
            assertThat(e.code).isEqualTo("PAYMENT_ALREADY_CONFIRMED")
            answer = HttpStatusCode.Conflict to """{"status":409,"code":"PAYMENT_ALREADY_CONFIRMED","paymentChannel":"APP"}"""
            val other =
                classToTest.confirmPayment(
                    3,
                    202,
                    ConfirmPaymentRequest(1, "CASH"),
                    "key-12345678",
                ).exceptionOrNull()
            assertThat((other as ApiException).paymentRef).isNull()
            assertThat(classToTest.changed.value).isEqualTo(0) // not a success
        }

    @Test
    fun `not collected sends the reason and no key`() =
        runBlocking {
            assertThat(classToTest.notCollected(3, 202, "Left without paying").isSuccess).isTrue()
            assertThat(calls.single())
                .isEqualTo("""POST clinics/3/finance/appointments/202/not-collected {"reason":"Left without paying"}""")
            assertThat(keys.single()).isNull()
        }

    @Test
    fun `history sends sort and dir as two parameters with page and size, and reads totalElements, totalPages and the per-currency totals`() =
        runBlocking {
            answer = HttpStatusCode.OK to
                """{"content":[{"ref":"PAY-1042","number":1042,"channel":"CLINIC","status":"PARTIALLY_REFUNDED","amountMinor":30000000,"refundedMinor":5000000,"collectedMinor":25000000,"currency":"UZS"}],
                "number":0,"size":8,"totalElements":37,"totalPages":5,
                "totals":[{"currency":"UZS","paymentCount":37,"grossMinor":910000000,"refundedMinor":5000000,"collectedMinor":905000000}],
                "timeZone":"Asia/Tashkent","from":null,"to":null}"""
            val h = classToTest.history(3, " ", "CLINIC", null, 22, "mtd", "amount", "asc", 0, 8).getOrThrow()
            assertThat(calls.single())
                .isEqualTo(
                    "GET clinics/3/finance/payment-history?page=0&size=8&channel=CLINIC&doctorId=22&period=mtd&sort=amount&dir=asc",
                )
            assertThat(h.total).isEqualTo(37L)
            assertThat(h.pages).isEqualTo(5)
            assertThat(h.totals.single().collectedMinor).isEqualTo(905_000_000L)
            assertThat(h.rows.single().collectedMinor).isEqualTo(25_000_000L)
            assertThat(h.timeZone).isEqualTo("Asia/Tashkent")
        }

    @Test
    fun `a history answer without totals reads as an empty list and one unreadable row is skipped`() =
        runBlocking {
            answer = HttpStatusCode.OK to """{"content":[{"ref":"PAY-1","number":1},{"number":"x"}],"totalElements":2,"totalPages":0}"""
            val h = classToTest.history(3, null, null, null, null, "all", "paidAt", "desc", 0, 12).getOrThrow()
            assertThat(h.totals).isEmpty()
            assertThat(h.rows.map { it.ref }).containsExactly("PAY-1")
            assertThat(h.pages).isEqualTo(1)
        }

    @Test
    fun `insights sends the currency only when one is chosen and reads the nested answer`() =
        runBlocking {
            answer = HttpStatusCode.OK to
                """{"period":{"code":"3m","bucket":"WEEK"},"currency":"UZS","otherCurrencies":["USD"],
                "collected":{"paymentCount":41,"collectedMinor":1220000000,"deltaPercent":11},
                "toApprove":{"count":4,"totals":[{"currency":"UZS","count":4,"amountMinor":120000000}]},
                "byService":{"items":[{"serviceTitle":null,"paymentCount":12,"collectedMinor":5}],"otherPaymentCount":3},
                "heatmap":[{"weekday":1,"hour":9,"paidVisits":7}],"busiestWeekday":1,"busiestHour":9}"""
            val i = classToTest.insights(3, "3m", null, "APP", null).getOrThrow()
            classToTest.insights(3, "3m", 22, null, "USD")
            assertThat(calls).containsExactly(
                "GET clinics/3/finance/insights?period=3m&channel=APP",
                "GET clinics/3/finance/insights?period=3m&doctorId=22&currency=USD",
            ).inOrder()
            assertThat(i.otherCurrencies).containsExactly("USD")
            assertThat(i.collected.deltaPercent).isEqualTo(11)
            assertThat(i.toApprove.totals.single().amountMinor).isEqualTo(120_000_000L)
            assertThat(i.byService.otherPaymentCount).isEqualTo(3L)
            assertThat(i.busiestHour).isEqualTo(9)
        }

    @Test
    fun `a payment detail without canRefund can be refunded when a route is listed and something is left`() =
        runBlocking {
            answer = HttpStatusCode.OK to """{"ref":"PAY-12","number":12,"currency":"UZS","amountMinor":100,"refundableMinor":100,"refundRoutes":["CLINIC"]}"""
            val p = classToTest.payment(3, "PAY-12").getOrThrow()
            assertThat(calls.single()).isEqualTo("GET clinics/3/finance/payment-history/PAY-12")
            assertThat(p.canRefund).isTrue()
            assertThat(p.copy(refundRoutes = emptyList()).canRefund).isFalse()
            assertThat(p.copy(refundableMinor = 0).canRefund).isFalse()
            assertThat(PaymentDetail(refundRoutes = listOf("CLINIC"), refundableMinor = 1).canRefund).isFalse()
        }

    @Test
    fun `a confirm, a refund, a receipt upload and touch each bump changed`() =
        runBlocking {
            answer = HttpStatusCode.OK to """{"paymentRef":"PAY-1"}"""
            classToTest.confirmPayment(3, 1, ConfirmPaymentRequest(1, "CASH"), "key-12345678")
            classToTest.refund(3, "PAY-1", RefundRequest(1, "CLINIC"), "key-12345678")
            classToTest.attachReceipt(3, "PAY-1", UploadFile(byteArrayOf(1, 2), "r.pdf", "application/pdf"))
            classToTest.notCollected(3, 2, "x")
            classToTest.touch()
            assertThat(classToTest.changed.value).isEqualTo(5)
            assertThat(calls[2]).startsWith("POST clinics/3/finance/payment-history/PAY-1/receipt")
        }
}
