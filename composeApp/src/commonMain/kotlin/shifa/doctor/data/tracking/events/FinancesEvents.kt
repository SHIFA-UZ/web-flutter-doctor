package shifa.doctor.data.tracking.events

/**
 * Finances (`ui/finances`, exec/doctor-app.md DOC-2): every event of the page, its sheets and its tabs, declared once
 * so later packages don't edit this file. Never a reference, a name, a note or an amount: `amountBucket` only.
 * Channel values are lower case: `app`, `clinic`, `all`. [reason] is always a `toFailureReason()` word.
 */
object FinancesEvents {
    /** [tab]: `insights` / `approvals` / `history`; [source]: `tap` / `link`. */
    data class TabSelected(
        val tab: String,
        val source: String,
    ) : TrackEvent("finances_tab_selected", "tab" to tab, "source" to source)

    /** [source]: `role` (no clinic with access) / `forbidden` (a 403 arrived). */
    data class NoAccessShown(
        val source: String,
    ) : TrackEvent("finances_no_access_shown", "source" to source)

    /** [filter]: `all` / `today` / `upcoming` / `overdue`. */
    data class ApprovalsFiltered(
        val filter: String,
        val hasSearch: Boolean,
        val hasDoctor: Boolean,
        val hasService: Boolean,
    ) : TrackEvent(
            "finances_approvals_filtered",
            "filter" to filter,
            "has_search" to hasSearch,
            "has_doctor" to hasDoctor,
            "has_service" to hasService,
        )

    /** [source]: `approvals` / `appointment`; [method]: `cash` / `card_external` / `transfer`. */
    data class PaymentConfirmed(
        val source: String,
        val method: String,
        val amountBucket: String?,
        val isAdjusted: Boolean,
        val hasReceipt: Boolean,
        val hasReference: Boolean,
    ) : TrackEvent(
            "finances_payment_confirmed",
            "source" to source,
            "method" to method,
            "amount_bucket" to amountBucket,
            "is_adjusted" to isAdjusted,
            "has_receipt" to hasReceipt,
            "has_reference" to hasReference,
        )

    data class PaymentConfirmFailed(
        val source: String,
        val method: String,
        val reason: String,
    ) : TrackEvent("finances_payment_confirm_failed", "source" to source, "method" to method, "reason" to reason)

    data class NotCollectedMarked(
        val source: String,
    ) : TrackEvent("finances_not_collected_marked", "source" to source)

    data class NotCollectedFailed(
        val source: String,
        val reason: String,
    ) : TrackEvent("finances_not_collected_failed", "source" to source, "reason" to reason)

    /** [source]: `confirm` / `detail` / `appointment`. */
    data class ReceiptAttached(
        val source: String,
    ) : TrackEvent("finances_receipt_attached", "source" to source)

    data class ReceiptAttachFailed(
        val source: String,
        val reason: String,
    ) : TrackEvent("finances_receipt_attach_failed", "source" to source, "reason" to reason)

    /** [source]: `history` / `approvals` / `appointment` / `link`. */
    data class PaymentOpened(
        val source: String,
    ) : TrackEvent("finances_payment_opened", "source" to source)

    /** [channel]: `all` / `app` / `clinic`; [status]: `all` / `paid` / `partially_refunded` / `refunded`. */
    data class HistoryFiltered(
        val channel: String,
        val status: String,
        val period: String,
        val hasSearch: Boolean,
        val hasDoctor: Boolean,
    ) : TrackEvent(
            "finances_history_filtered",
            "channel" to channel,
            "status" to status,
            "period" to period,
            "has_search" to hasSearch,
            "has_doctor" to hasDoctor,
        )

    /** [column]: the History `sort` value (`paidAt` as `paid_at`, …). */
    data class HistorySorted(
        val column: String,
        val descending: Boolean,
    ) : TrackEvent("finances_history_sorted", "column" to column, "descending" to descending)

    /** [route]: `clinic` / `card`; [refundReason]: `none` / `visit_cancelled` / … (lower case). */
    data class RefundRecorded(
        val route: String,
        val amountBucket: String?,
        val isFull: Boolean,
        val refundReason: String,
    ) : TrackEvent(
            "finances_refund_recorded",
            "route" to route,
            "amount_bucket" to amountBucket,
            "is_full" to isFull,
            "refund_reason" to refundReason,
        )

    data class RefundFailed(
        val route: String,
        val reason: String,
    ) : TrackEvent("finances_refund_failed", "route" to route, "reason" to reason)

    /** [period]: `30d` / `mtd` / `3m` / `6m`; [channel] as [HistoryFiltered]. */
    data class InsightsFiltered(
        val period: String,
        val channel: String,
        val hasDoctor: Boolean,
    ) : TrackEvent("finances_insights_filtered", "period" to period, "channel" to channel, "has_doctor" to hasDoctor)
}
