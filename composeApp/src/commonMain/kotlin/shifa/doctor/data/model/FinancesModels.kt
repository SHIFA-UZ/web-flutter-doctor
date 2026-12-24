package shifa.doctor.data.model

import kotlinx.serialization.Serializable

// Finances (exec/doctor-app.md section 4; backend BE-W6..W9, BE-R3..R5). Money is Long minor units. Every currency is
// nullable with no default (the reader coerces, so a default code would turn a missing currency into that one) and
// every count is a Long, as the server sends it.

// ----- shared -----

/** One currency's sum: every total that could span currencies is a list of these, never added together. */
@Serializable
data class CurrencyTotal(
    val currency: String? = null,
    val count: Long = 0,
    val amountMinor: Long = 0,
)

/** A filter option (a doctor of the Approvals answer). */
@Serializable
data class FinanceOption(
    val id: Long = 0,
    val name: String? = null,
    val count: Long? = null,
)

// ----- approvals -----

@Serializable
data class ApprovalRow(
    val appointmentId: Long = 0,
    val startAt: String? = null,
    val endAt: String? = null,
    val clinicDay: String? = null,
    val bucket: String? = null,
    val canConfirm: Boolean = false, // false when missing: never fail open
    val hint: String? = null,
    val appointmentStatus: String? = null,
    val patientId: Long? = null,
    val patientName: String? = null,
    val doctorId: Long? = null,
    val doctorName: String? = null,
    val serviceId: Long? = null,
    val serviceTitle: String? = null,
    val priceMinor: Long = 0,
    val currency: String? = null,
)

@Serializable
data class ApprovalCounts(
    val all: Long = 0,
    val today: Long = 0,
    val upcoming: Long = 0,
    val overdue: Long = 0,
)

@Serializable
data class ApprovalGroup(
    val bucket: String? = null,
    val clinicDay: String? = null, // null for the one OVERDUE group
    val count: Long = 0,
    val totals: List<CurrencyTotal> = emptyList(),
)

@Serializable
data class ConfirmedRow(
    val paymentRef: String = "",
    val paymentNumber: Long? = null,
    val appointmentId: Long? = null,
    val patientId: Long? = null,
    val patientName: String? = null,
    val doctorName: String? = null,
    val serviceTitle: String? = null,
    val amountMinor: Long = 0,
    val currency: String? = null,
    val method: String? = null,
    val paidAt: String? = null,
    val confirmedByName: String? = null,
    val hasReceipt: Boolean = false,
)

/** One page of approvals as the repository returns it (not serializable). */
class Approvals(
    val rows: List<ApprovalRow>,
    val last: Boolean,
    val counts: ApprovalCounts,
    val count: Long,
    val totals: List<CurrencyTotal>,
    val groups: List<ApprovalGroup>,
    val doctors: List<FinanceOption>,
    val services: List<String>,
    val confirmedToday: List<ConfirmedRow>,
    val confirmedTodayCount: Long,
    val confirmedTodayTotals: List<CurrencyTotal>,
    val timeZone: String?,
    val truncated: Boolean,
)

// ----- confirm and not collected -----

@Serializable
data class ConfirmPaymentRequest(
    val amountMinor: Long,
    val method: String,
    val currency: String? = null,
    val note: String? = null,
    val reference: String? = null,
    val serviceKey: String? = null, // a plan-services row's `key`, sent unchanged
)

@Serializable
data class PaymentConfirmed(
    val paymentRef: String = "",
    val paidAt: String? = null,
    val receiptFailed: Boolean = false, // set by the app after a failed receipt upload; the server never sends it
)

@Serializable
data class NotCollectedRequest(
    val reason: String,
)

// ----- history, detail, refund -----

/** A History row. Not `PaymentRow`: that name is taken in `data.finance`. */
@Serializable
data class HistoryPayment(
    val ref: String = "",
    val number: Long = 0,
    val channel: String? = null,
    val status: String? = null,
    val amountMinor: Long = 0,
    val refundedMinor: Long = 0,
    val collectedMinor: Long = 0,
    val currency: String? = null,
    val paidAt: String? = null,
    val providerCode: String? = null,
    val providerName: String? = null,
    val clinicMethod: String? = null,
    val patientId: Long? = null,
    val patientName: String? = null,
    val appointmentId: Long? = null,
    val appointmentStartAt: String? = null,
    val serviceTitle: String? = null,
    val doctorId: Long? = null,
    val doctorName: String? = null,
    val hasReceipt: Boolean = false,
    val refundDue: Boolean = false, // the visit owes a refund and this line still holds money
)

/** One currency's sums over the whole filtered History. Not a [CurrencyTotal]: other field names. */
@Serializable
data class PaymentTotals(
    val currency: String? = null,
    val paymentCount: Long = 0,
    val grossMinor: Long = 0,
    val refundedMinor: Long = 0,
    val collectedMinor: Long = 0,
)

/** One History page (not serializable): [total] = `totalElements`, [pages] = `totalPages` (at least 1). */
class PaymentHistory(
    val rows: List<HistoryPayment>,
    val total: Long,
    val pages: Int,
    val totals: List<PaymentTotals>,
    val timeZone: String?,
)

@Serializable
data class ReceiptInfo(
    val fileName: String? = null,
    val contentType: String? = null,
    val sizeBytes: Long? = null,
    val uploadedAt: String? = null,
)

@Serializable
data class RefundRow(
    val id: Long = 0,
    val amountMinor: Long = 0,
    val currency: String? = null,
    val route: String? = null,
    val status: String? = null,
    val reasonCode: String? = null,
    val byName: String? = null,
    val createdAt: String? = null,
)

/** `GET …/payment-history/{ref}`: every [HistoryPayment] field again, then the detail. */
@Serializable
data class PaymentDetail(
    val ref: String = "",
    val number: Long = 0,
    val channel: String? = null,
    val status: String? = null,
    val amountMinor: Long = 0,
    val refundedMinor: Long = 0,
    val collectedMinor: Long = 0,
    val currency: String? = null,
    val paidAt: String? = null,
    val providerCode: String? = null,
    val providerName: String? = null,
    val clinicMethod: String? = null,
    val patientId: Long? = null,
    val patientName: String? = null,
    val appointmentId: Long? = null,
    val appointmentStartAt: String? = null,
    val serviceTitle: String? = null,
    val doctorId: Long? = null,
    val doctorName: String? = null,
    val hasReceipt: Boolean = false,
    val refundDue: Boolean = false, // as on the History row
    val confirmedByName: String? = null,
    val note: String? = null,
    val reference: String? = null,
    val receipt: ReceiptInfo? = null,
    val canAttachReceipt: Boolean = false,
    val refundableMinor: Long = 0,
    val refundRoutes: List<String> = emptyList(),
    val refunds: List<RefundRow> = emptyList(),
) {
    /** The server sends no canRefund: a route is listed, something is left, and the currency is known. */
    val canRefund: Boolean get() = refundRoutes.isNotEmpty() && refundableMinor > 0 && currency != null
}

/** No currency (the refund takes the payment's) and no note (the design has none). */
@Serializable
data class RefundRequest(
    val amountMinor: Long,
    val route: String,
    val reasonCode: String? = null,
)

// ----- insights -----

@Serializable
data class InsightPeriod(
    val code: String? = null,
    val from: String? = null,
    val to: String? = null,
    val timeZone: String? = null,
    val bucket: String? = null, // WEEK | MONTH
)

/** The blocks collected, app and clinic. deltaPercent is set on collected only, sharePercent on app and clinic only. */
@Serializable
data class InsightSums(
    val paymentCount: Long = 0,
    val grossMinor: Long = 0,
    val refundedMinor: Long = 0,
    val refundCount: Long = 0,
    val collectedMinor: Long = 0,
    val deltaPercent: Int? = null, // null: nothing collected before, or beyond ±999 % (no meaningful change)
    val sharePercent: Int? = null,
)

@Serializable
data class ToApprove(
    val count: Long = 0,
    val totals: List<CurrencyTotal> = emptyList(),
)

@Serializable
data class InsightBucket(
    val from: String? = null,
    val to: String? = null,
    val paymentCount: Long = 0,
    val appCollectedMinor: Long = 0,
    val clinicCollectedMinor: Long = 0,
    val collectedMinor: Long = 0,
)

@Serializable
data class InsightService(
    val serviceTitle: String? = null,
    val paymentCount: Long = 0,
    val appCollectedMinor: Long = 0,
    val clinicCollectedMinor: Long = 0,
    val collectedMinor: Long = 0,
)

@Serializable
data class InsightServices(
    val items: List<InsightService> = emptyList(),
    val otherPaymentCount: Long = 0,
    val otherCollectedMinor: Long = 0,
)

@Serializable
data class InsightDoctor(
    val doctorId: Long? = null,
    val doctorName: String? = null,
    val paymentCount: Long = 0,
    val collectedMinor: Long = 0,
    val sharePercent: Int? = null,
)

@Serializable
data class InsightDoctors(
    val items: List<InsightDoctor> = emptyList(),
    val otherPaymentCount: Long = 0,
    val otherCollectedMinor: Long = 0,
)

@Serializable
data class InsightHeatCell(
    val weekday: Int = 0,
    val hour: Int = 0,
    val paidVisits: Long = 0,
)

/** `GET …/finance/insights`: one currency per answer; `otherCurrencies` lists the rest. */
@Serializable
data class Insights(
    val period: InsightPeriod = InsightPeriod(),
    val currency: String? = null,
    val otherCurrencies: List<String> = emptyList(),
    val collected: InsightSums = InsightSums(),
    val app: InsightSums = InsightSums(),
    val clinic: InsightSums = InsightSums(),
    val toApprove: ToApprove = ToApprove(),
    val trend: List<InsightBucket> = emptyList(),
    val byService: InsightServices = InsightServices(),
    val byDoctor: InsightDoctors = InsightDoctors(),
    val heatmap: List<InsightHeatCell> = emptyList(),
    val busiestWeekday: Int? = null,
    val busiestHour: Int? = null,
)
