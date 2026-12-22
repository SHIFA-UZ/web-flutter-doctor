package shifa.doctor.data.finance

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.readBytes
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import shifa.doctor.data.api.ApiConfig
import shifa.doctor.data.api.IDEMPOTENCY_HEADER
import shifa.doctor.data.api.apiCall
import shifa.doctor.data.api.apiJson
import shifa.doctor.data.api.endpointMissing
import shifa.doctor.data.api.fileTimeout
import shifa.doctor.data.api.httpClient
import shifa.doctor.data.api.rows
import shifa.doctor.data.documents.UploadFile
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.ApprovalCounts
import shifa.doctor.data.model.ApprovalGroup
import shifa.doctor.data.model.ApprovalRow
import shifa.doctor.data.model.Approvals
import shifa.doctor.data.model.ConfirmPaymentRequest
import shifa.doctor.data.model.ConfirmedRow
import shifa.doctor.data.model.CurrencyTotal
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.HistoryPayment
import shifa.doctor.data.model.Insights
import shifa.doctor.data.model.NotCollectedRequest
import shifa.doctor.data.model.PaymentConfirmed
import shifa.doctor.data.model.PaymentDetail
import shifa.doctor.data.model.PaymentHistory
import shifa.doctor.data.model.PaymentTotals
import shifa.doctor.data.model.RefundRequest

/**
 * Finances (exec/doctor-app.md section 4): Approvals, confirm and not-collected, History, payment detail, receipts,
 * refunds and Insights. Lists are read row by row, so one bad row never drops the page. A 409 stays the failure it is
 * (409 `PAYMENT_ALREADY_CONFIRMED` is never a success; its `paymentRef` is on the exception). [changed] tells every
 * Finances list and the shell's badge to read again.
 */
class FinancesRepository(
    private val client: () -> HttpClient = { httpClient },
) {
    private val _changed = MutableStateFlow(0)

    /** +1 after every successful confirm, not-collected, refund or receipt upload, and on [touch]. */
    val changed: StateFlow<Int> = _changed.asStateFlow()

    /** A money sheet was closed after an unknown outcome, or the visit is already paid: every list reads again. */
    fun touch() = _changed.update { it + 1 }

    suspend fun approvals(
        clinicId: Long,
        filter: String,
        q: String?,
        doctorId: Long?,
        service: String?,
        page: Int,
        size: Int = 50,
    ): Result<Approvals> =
        apiCall<JsonObject> {
            client().get(ApiConfig.Endpoints.financeApprovals(clinicId)) {
                parameter("filter", filter)
                q?.takeIf { it.isNotBlank() }?.let { parameter("q", it) }
                doctorId?.let { parameter("doctorId", it) }
                service?.takeIf { it.isNotBlank() }?.let { parameter("service", it) }
                parameter("page", page)
                parameter("size", size)
            }
        }.mapCatching { obj ->
            val rows = obj.list("content")?.rows(ApprovalRow.serializer(), "approvals") ?: throw unreadable()
            Approvals(
                rows = rows,
                total = obj.read("totalElements", Long.serializer()) ?: rows.size.toLong(),
                last = obj.read("last", Boolean.serializer()) ?: true,
                counts = obj.read("counts", ApprovalCounts.serializer()) ?: ApprovalCounts(),
                count = obj.read("count", Long.serializer()) ?: 0,
                totals = obj.list("totals")?.rows(CurrencyTotal.serializer(), "approval totals").orEmpty(),
                groups = obj.list("groups")?.rows(ApprovalGroup.serializer(), "approval groups").orEmpty(),
                doctors = obj.list("doctors")?.rows(FinanceOption.serializer(), "approval doctors").orEmpty(),
                services = obj.read("services", ListSerializer(String.serializer())).orEmpty(),
                confirmedToday =
                    obj.list("confirmedToday")?.rows(ConfirmedRow.serializer(), "confirmed today").orEmpty(),
                confirmedTodayCount = obj.read("confirmedTodayCount", Long.serializer()) ?: 0,
                confirmedTodayTotals =
                    obj.list("confirmedTodayTotals")?.rows(CurrencyTotal.serializer(), "confirmed totals").orEmpty(),
                timeZone = obj.read("timeZone", String.serializer()),
                truncated = obj.read("truncated", Boolean.serializer()) ?: false,
            )
        }

    /** The badge: `GET …/approvals/count`'s `count`. A route the backend doesn't have yet is 0. */
    suspend fun approvalsCount(clinicId: Long): Result<Long> =
        apiCall<CountBody> { client().get(ApiConfig.Endpoints.financeApprovalsCount(clinicId)) }
            .map { it.count }
            .recoverCatching { if (it.endpointMissing) 0L else throw it }

    /** [key]: the sheet's [IDEMPOTENCY_HEADER], the same for every retry (made by the caller). JSON, not multipart. */
    suspend fun confirmPayment(
        clinicId: Long,
        appointmentId: Long,
        body: ConfirmPaymentRequest,
        key: String,
    ): Result<PaymentConfirmed> =
        apiCall<PaymentConfirmed> {
            client().post(ApiConfig.Endpoints.financeConfirmPayment(clinicId, appointmentId)) {
                header(IDEMPOTENCY_HEADER, key)
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }.onSuccess { touch() }

    /** No key: a repeat returns the first mark and no money moves. */
    suspend fun notCollected(
        clinicId: Long,
        appointmentId: Long,
        reason: String,
    ): Result<Unit> =
        apiCall<Unit> {
            client().post(ApiConfig.Endpoints.financeNotCollected(clinicId, appointmentId)) {
                contentType(ContentType.Application.Json)
                setBody(NotCollectedRequest(reason))
            }
        }.onSuccess { touch() }

    suspend fun history(
        clinicId: Long,
        q: String?,
        channel: String?,
        status: String?,
        doctorId: Long?,
        period: String,
        sort: String,
        dir: String,
        page: Int,
        size: Int,
    ): Result<PaymentHistory> =
        apiCall<JsonObject> {
            client().get(ApiConfig.Endpoints.financePaymentHistory(clinicId)) {
                parameter("page", page)
                parameter("size", size)
                q?.takeIf { it.isNotBlank() }?.let { parameter("q", it) }
                channel?.takeIf { it.isNotBlank() }?.let { parameter("channel", it) }
                status?.takeIf { it.isNotBlank() }?.let { parameter("status", it) }
                doctorId?.let { parameter("doctorId", it) }
                parameter("period", period)
                parameter("sort", sort)
                parameter("dir", dir)
            }
        }.mapCatching { obj ->
            val rows = obj.list("content")?.rows(HistoryPayment.serializer(), "payment history") ?: throw unreadable()
            PaymentHistory(
                rows = rows,
                total = obj.read("totalElements", Long.serializer()) ?: rows.size.toLong(),
                pages = (obj.read("totalPages", Int.serializer()) ?: 1).coerceAtLeast(1),
                totals = obj.list("totals")?.rows(PaymentTotals.serializer(), "history totals").orEmpty(),
                timeZone = obj.read("timeZone", String.serializer()),
            )
        }

    suspend fun payment(
        clinicId: Long,
        ref: String,
    ): Result<PaymentDetail> =
        apiCall<PaymentDetail> { client().get(ApiConfig.Endpoints.financePayment(clinicId, ref)) }

    /** `POST …/receipt`, one multipart part `file`; the answer is not read (the caller reads the detail again). */
    suspend fun attachReceipt(
        clinicId: Long,
        ref: String,
        file: UploadFile,
    ): Result<Unit> =
        apiCall<Unit> {
            client().submitFormWithBinaryData(
                ApiConfig.Endpoints.financeReceipt(clinicId, ref),
                formData {
                    append(
                        "file",
                        file.bytes,
                        Headers.build {
                            append(HttpHeaders.ContentType, file.mime)
                            // Quotes would end the header value early.
                            append(HttpHeaders.ContentDisposition, "filename=\"${file.fileName.replace("\"", "")}\"")
                        },
                    )
                },
            ) { fileTimeout() }
        }.onSuccess { touch() }

    /** The receipt's bytes (streamed by the authorised route, never a storage link); 404 when there is none. */
    suspend fun receipt(
        clinicId: Long,
        ref: String,
    ): Result<ByteArray> =
        apiCall<HttpResponse> { client().get(ApiConfig.Endpoints.financeReceipt(clinicId, ref)) { fileTimeout() } }
            .map { it.readBytes() }

    /** [key] as for [confirmPayment]. The 201 body is not read: the caller reads the detail again. */
    suspend fun refund(
        clinicId: Long,
        ref: String,
        body: RefundRequest,
        key: String,
    ): Result<Unit> =
        apiCall<Unit> {
            client().post(ApiConfig.Endpoints.financeRefunds(clinicId, ref)) {
                header(IDEMPOTENCY_HEADER, key)
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }.onSuccess { touch() }

    /** [currency] is sent only after the user chose one in the currency switch. */
    suspend fun insights(
        clinicId: Long,
        period: String,
        doctorId: Long?,
        channel: String?,
        currency: String?,
    ): Result<Insights> =
        apiCall<Insights> {
            client().get(ApiConfig.Endpoints.financeInsights(clinicId)) {
                parameter("period", period)
                doctorId?.let { parameter("doctorId", it) }
                channel?.takeIf { it.isNotBlank() }?.let { parameter("channel", it) }
                currency?.let { parameter("currency", it) }
            }
        }

    @Serializable
    private class CountBody(
        val count: Long = 0,
    )

    private fun JsonObject.list(key: String): List<JsonElement>? = (get(key) as? JsonArray)?.toList()

    // One key of a page read on its own: missing or unreadable is null, and the caller's default applies.
    private fun <T> JsonObject.read(
        key: String,
        serializer: KSerializer<T>,
    ): T? = get(key)?.let { runCatching { apiJson.decodeFromJsonElement(serializer, it) }.getOrNull() }

    private fun unreadable() = ApiException.ServerError(200, null, null)
}

val financesRepository by lazy { FinancesRepository() }
