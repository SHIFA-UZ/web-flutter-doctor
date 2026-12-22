package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import shifa.doctor.data.api.endpointMissing
import shifa.doctor.data.api.requestId
import shifa.doctor.data.api.toFailureReason
import shifa.doctor.data.api.toUserMessage
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.finance.financesRepository
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.model.PaymentDetail
import shifa.doctor.data.model.RefundRow
import shifa.doctor.data.tracking.Tracker
import shifa.doctor.data.tracking.Tracking
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.clinicFinanceLoadFailed
import shifa.doctor.generated.resources.close
import shifa.doctor.generated.resources.doctor
import shifa.doctor.generated.resources.financesAddReceipt
import shifa.doctor.generated.resources.financesColAppointment
import shifa.doctor.generated.resources.financesDownloadReceipt
import shifa.doctor.generated.resources.financesFactConfirmedBy
import shifa.doctor.generated.resources.financesFactReceipt
import shifa.doctor.generated.resources.financesFactReference
import shifa.doctor.generated.resources.financesNoteLabel
import shifa.doctor.generated.resources.financesOpenAppointment
import shifa.doctor.generated.resources.financesPaidAtClinic
import shifa.doctor.generated.resources.financesPaidInApp
import shifa.doctor.generated.resources.financesPaymentNotFound
import shifa.doctor.generated.resources.financesPaymentTitle
import shifa.doctor.generated.resources.financesReceiptAdded
import shifa.doctor.generated.resources.financesReceiptDownloadFailed
import shifa.doctor.generated.resources.financesReceiptFailed
import shifa.doctor.generated.resources.financesReceiptHint
import shifa.doctor.generated.resources.financesReceiptSaved
import shifa.doctor.generated.resources.financesRefundPayment
import shifa.doctor.generated.resources.financesRefundReasonCancelled
import shifa.doctor.generated.resources.financesRefundReasonComplaint
import shifa.doctor.generated.resources.financesRefundReasonNotProvided
import shifa.doctor.generated.resources.financesRefundReasonOvercharge
import shifa.doctor.generated.resources.financesRefundRouteCard
import shifa.doctor.generated.resources.financesRefundRouteClinic
import shifa.doctor.generated.resources.financesRefundStateFailed
import shifa.doctor.generated.resources.financesRefundStateOnItsWay
import shifa.doctor.generated.resources.financesRefunded
import shifa.doctor.generated.resources.financesServiceLabel
import shifa.doctor.generated.resources.ic_download_16
import shifa.doctor.generated.resources.ic_upload_16
import shifa.doctor.generated.resources.offlineActionUnavailable
import shifa.doctor.generated.resources.other
import shifa.doctor.generated.resources.patient
import shifa.doctor.generated.resources.patientIdLabel
import shifa.doctor.generated.resources.paymentRefunded
import shifa.doctor.generated.resources.retry
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.emailcode.codeBanner
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.widgets.LocalWideLayout
import shifa.doctor.ui.widgets.ShifaLink
import shifa.doctor.ui.widgets.ShifaLoadError
import shifa.doctor.ui.widgets.ShifaPrimaryButton
import shifa.doctor.ui.widgets.ShifaSecondaryButton
import shifa.doctor.ui.widgets.ShifaSheetHost
import shifa.doctor.ui.widgets.ShifaSkeleton
import shifa.doctor.ui.widgets.ShifaTag
import shifa.doctor.ui.widgets.ShifaTertiaryButton
import shifa.doctor.ui.widgets.ShifaTray
import shifa.doctor.ui.widgets.StatusBadge
import shifa.doctor.utils.DocumentKinds
import shifa.doctor.utils.DocumentPickerResult
import shifa.doctor.utils.PracticeClock
import shifa.doctor.utils.displayDate
import shifa.doctor.utils.displayTime
import shifa.doctor.utils.rememberDocumentPickerLauncher
import shifa.doctor.utils.rememberFileSaver
import shifa.doctor.utils.safeFileName
import shifa.doctor.utils.tr

@Stable
data class PaymentDetailUiState(
    val ref: String,
    val zone: String?, // the clinic's: the detail answer carries none
    val payment: PaymentDetail? = null,
    val loading: Boolean = true,
    val error: CodeBanner? = null, // the last read failed
    val notFound: Boolean = false,
    val forbidden: Boolean = false, // a 403: the opener shows no access
    val refunding: Boolean = false, // the refund step is shown
    // The payment on screen may be out of date (every open, after the refund step, after a receipt upload): Refund and
    // Add receipt stay off until one read of it succeeded (rule 14).
    val stale: Boolean = false,
    val receiptBusy: Boolean = false, // an upload or a download runs
    val receiptError: StringResource? = null, // the picked file is no receipt (checked before any call)
    val banner: CodeBanner? = null,
    val download: Pair<String, ByteArray>? = null, // read, waiting for the shown sheet to save it
) {
    val offersDownload: Boolean get() = payment?.receipt != null
    val offersAddReceipt: Boolean get() = payment?.let { it.canAttachReceipt && it.receipt == null } == true
    val offersRefund: Boolean get() = payment?.canRefund == true
    val refundEnabled: Boolean get() = !stale && !loading && !receiptBusy
    val addReceiptEnabled: Boolean get() = !stale && !receiptBusy
}

/**
 * One payment of History (DOC-7): facts, refunds, the receipt and the way into the refund step. Kept per clinic and
 * reference; [open] starts every showing with Refund off ([PaymentDetailUiState.stale]) until the payment was read.
 */
class PaymentDetailViewModel(
    private val clinic: MyClinic,
    ref: String,
    private val repo: FinancesRepository = financesRepository,
    private val tracker: Tracker = Tracking,
) : ViewModel() {
    private val _state = MutableStateFlow(PaymentDetailUiState(ref, clinic.timeZone))
    val state: StateFlow<PaymentDetailUiState> = _state.asStateFlow()
    private var reading: Job? = null

    private val ref get() = _state.value.ref

    /** The sheet is shown: Refund off until the payment was read, then read it. */
    fun open() {
        _state.update {
            it.copy(
                refunding = false,
                stale = true,
                forbidden = false,
                notFound = false,
                error = null,
                banner = null,
                receiptError = null,
            )
        }
        // A receipt read while the sheet was closed is not saved now; its download ends with it.
        if (_state.value.download != null) _state.update { it.copy(download = null, receiptBusy = false) }
        load()
    }

    fun load() {
        reading?.cancel()
        _state.update { it.copy(loading = true) }
        reading =
            viewModelScope.launch {
                repo.payment(clinic.clinicId, ref).fold(
                    onSuccess = { p ->
                        _state.update {
                            it.copy(payment = p, loading = false, error = null, notFound = false, stale = false)
                        }
                    },
                    onFailure = { e ->
                        when {
                            e.isForbidden -> forbidden()
                            e.endpointMissing ->
                                _state.update {
                                    it.copy(
                                        loading = false,
                                        notFound = true,
                                        payment = null,
                                        error = null,
                                        refunding = false,
                                    )
                                }
                            else -> {
                                val text = e.toUserMessage(Res.string.clinicFinanceLoadFailed)
                                val error = CodeBanner(text, requestId = e.requestId)
                                _state.update { it.copy(loading = false, error = error) }
                            }
                        }
                    },
                )
            }
    }

    fun refund() {
        val s = _state.value
        if (s.offersRefund && s.refundEnabled) _state.update { it.copy(refunding = true, banner = null) }
    }

    /** Back from the refund step: after an unknown outcome or a refusal the figures may have changed. */
    fun backFromRefund() {
        _state.update { it.copy(refunding = false, stale = true) }
        load()
    }

    fun refunded(amountMinor: Long) {
        val p = _state.value.payment
        _state.update {
            it.copy(
                refunding = false,
                stale = true,
                banner =
                    CodeBanner(
                        Res.string.financesRefunded,
                        error = false,
                        args = listOf(moneyText(amountMinor, p?.currency), p?.patientName ?: "—", payRef(ref)),
                    ),
            )
        }
        load()
    }

    /** A 403 from any call of the sheet or its refund step. */
    fun forbidden() =
        _state.update { it.copy(loading = false, refunding = false, receiptBusy = false, forbidden = true) }

    /** [file] null: the picker was cancelled. A file that is no receipt is refused before any call. */
    fun pickReceipt(file: DocumentPickerResult?) {
        if (file == null || !_state.value.addReceiptEnabled) return
        receiptProblem(file)?.let { problem -> return _state.update { it.copy(receiptError = problem) } }
        _state.update { it.copy(receiptBusy = true, receiptError = null, banner = null) }
        viewModelScope.launch {
            repo.attachReceipt(clinic.clinicId, ref, file.toReceipt()).fold(
                onSuccess = {
                    tracker.track(FinancesEvents.ReceiptAttached("detail"))
                    val added = CodeBanner(Res.string.financesReceiptAdded, error = false)
                    _state.update { it.copy(receiptBusy = false, stale = true, banner = added) }
                    load()
                },
                onFailure = { e ->
                    tracker.track(FinancesEvents.ReceiptAttachFailed("detail", e.toFailureReason()))
                    if (e.isForbidden) return@fold forbidden()
                    val text =
                        if (e is ApiException.NetworkError) {
                            Res.string.offlineActionUnavailable
                        } else {
                            Res.string.financesReceiptFailed
                        }
                    _state.update { it.copy(receiptBusy = false, banner = CodeBanner(text, requestId = e.requestId)) }
                },
            )
        }
    }

    /** Reads the receipt; the shown sheet saves [PaymentDetailUiState.download] and reports to [downloaded]. */
    fun downloadReceipt() {
        val receipt = _state.value.payment?.receipt ?: return
        if (_state.value.receiptBusy) return
        _state.update { it.copy(receiptBusy = true, banner = null) }
        viewModelScope.launch {
            repo.receipt(clinic.clinicId, ref).fold(
                onSuccess = { bytes ->
                    val name = safeFileName(receipt.fileName ?: "receipt-$ref")
                    _state.update { it.copy(download = name to bytes) }
                },
                onFailure = { e ->
                    if (e.isForbidden) return@fold forbidden()
                    val failed = CodeBanner(Res.string.financesReceiptDownloadFailed, requestId = e.requestId)
                    _state.update { it.copy(receiptBusy = false, banner = failed) }
                },
            )
        }
    }

    /** [savedName]: the name the platform saved the file under; null when it could not save it. */
    fun downloaded(savedName: String?) {
        val banner =
            savedName?.let { CodeBanner(Res.string.financesReceiptSaved, error = false, args = listOf(it)) }
                ?: CodeBanner(Res.string.financesReceiptDownloadFailed)
        _state.update { it.copy(download = null, receiptBusy = false, banner = banner) }
    }

    fun dismissBanner() = _state.update { it.copy(banner = null) }

    private val Throwable.isForbidden get() = (this as? ApiException)?.status == 403
}

/** One payment of History (DOC-7): facts, refunds, the receipt. [source]: the caller fires `payment_opened`. */
@Composable
internal fun PaymentDetailSheet(
    clinic: MyClinic,
    ref: String,
    @Suppress("UNUSED_PARAMETER") source: String,
    onClose: () -> Unit,
    onOpenAppointment: (PaymentDetail) -> Unit,
    onForbidden: () -> Unit,
) {
    val viewModel = viewModel(key = "payment-detail-${clinic.clinicId}-$ref") { PaymentDetailViewModel(clinic, ref) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val saver = rememberFileSaver()
    val pick = rememberDocumentPickerLauncher(DocumentKinds.ChatAttachment, viewModel::pickReceipt)
    val forbid by rememberUpdatedState(onForbidden)
    LaunchedEffect(viewModel) {
        // open() first: a 403 or a receipt of an earlier showing is cleared before either is watched.
        viewModel.open()
        launch { viewModel.state.map { it.forbidden }.distinctUntilChanged().collect { if (it) forbid() } }
        viewModel.state.mapNotNull { it.download }.distinctUntilChanged().collect { (name, bytes) ->
            viewModel.downloaded(saver.saveFile(name, bytes).getOrNull())
        }
    }
    // The refund step closes only through its own Back: a scrim tap must not skip its lock.
    ShifaSheetHost(onClose, confirmHide = { !state.refunding }) {
        val payment = state.payment
        if (state.refunding && payment != null) {
            RefundStep(clinic.clinicId, payment, viewModel::backFromRefund, viewModel::refunded, viewModel::forbidden)
        } else {
            PaymentDetailSheetContent(
                state,
                onClose = onClose,
                onRetry = viewModel::load,
                onOpenAppointment = {
                    onClose()
                    payment?.let(onOpenAppointment)
                },
                onDownload = viewModel::downloadReceipt,
                onAddReceipt = pick,
                onRefund = viewModel::refund,
                onDismissBanner = viewModel::dismissBanner,
            )
        }
    }
}

/** Stateless: the payment's tray (previews and screenshots draw it without a host). */
@Composable
internal fun PaymentDetailSheetContent(
    state: PaymentDetailUiState,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onOpenAppointment: () -> Unit,
    onDownload: () -> Unit,
    onAddReceipt: () -> Unit,
    onRefund: () -> Unit,
    onDismissBanner: () -> Unit,
) = ShifaTray(tr(Res.string.financesPaymentTitle, payRef(state.ref)), onClose) {
    val p = state.payment
    Column(
        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(ShifaSize.S12),
    ) {
        paidWhere(p?.channel)?.let {
            Text(tr(it), style = ShifaTextStyles.metaSmall(), color = ShifaColors.Text.Secondary)
        }
        codeBanner(state.banner, onDismissBanner)?.invoke()
        when {
            state.notFound -> {
                Text(
                    tr(Res.string.financesPaymentNotFound),
                    style = ShifaTextStyles.bodyText(),
                    color = ShifaColors.Text.Primary,
                )
                ShifaSecondaryButton(tr(Res.string.close), onClose, Modifier.fillMaxWidth())
            }
            p != null -> {
                // A later read failed: the payment stays, Refund stays off (stale) until Retry succeeds.
                state.error?.let { e ->
                    codeBanner(e)?.invoke()
                    ShifaLink(tr(Res.string.retry), onRetry, enabled = !state.loading)
                }
                Payment(p, state.zone)
                state.receiptError?.let {
                    Text(tr(it), style = ShifaTextStyles.metaSmall(), color = ShifaColors.Text.Error)
                }
                Actions(state, p, onOpenAppointment, onDownload, onAddReceipt, onRefund)
            }
            state.error != null ->
                ShifaLoadError(tr(state.error.text), onRetry, requestId = state.error.requestId)
            else -> repeat(SKELETON_LINES) { ShifaSkeleton(Modifier.fillMaxWidth().height(ShifaSize.S20)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Payment(
    p: PaymentDetail,
    zone: String?,
) = Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S12)) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8),
        verticalArrangement = Arrangement.spacedBy(ShifaSize.S8),
    ) {
        StatusBadge(statusLabel(p.status, p.channel), tone = statusTone(p.status))
        p.channel?.let { ShifaTag(channelLabel(it)) }
    }
    Text(
        moneyText(p.amountMinor, p.currency),
        style = ShifaTextStyles.subHeaderTitle(),
        color = if (p.status == "REFUNDED") ShifaColors.Text.Secondary else ShifaColors.Text.Primary,
    )
    val patientId = p.patientId?.let { tr(Res.string.patientIdLabel, it) }
    Fact(tr(Res.string.patient), listOfNotNull(p.patientName, patientId).joinToString(" · "))
    Fact(tr(Res.string.financesColAppointment), at(p.appointmentStartAt, zone))
    Fact(tr(Res.string.financesServiceLabel), p.serviceTitle)
    Fact(tr(Res.string.doctor), p.doctorName)
    paidWhere(p.channel)?.let { label ->
        val method = if (p.channel == "CLINIC") deskMethodLabel(p.clinicMethod) else p.providerName
        Fact(tr(label), listOfNotNull(method?.ifBlank { null }, at(p.paidAt, zone)).joinToString(" · "))
    }
    Fact(tr(Res.string.financesFactConfirmedBy), p.confirmedByName)
    Fact(tr(Res.string.financesFactReference), p.reference)
    Fact(tr(Res.string.financesNoteLabel), p.note)
    Fact(tr(Res.string.financesFactReceipt), p.receipt?.fileName)
    p.refunds.forEach { Fact(tr(Res.string.paymentRefunded), refundLine(it, zone)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(
    state: PaymentDetailUiState,
    p: PaymentDetail,
    onOpenAppointment: () -> Unit,
    onDownload: () -> Unit,
    onAddReceipt: () -> Unit,
    onRefund: () -> Unit,
) {
    val wide = LocalWideLayout.current
    val full = if (wide) Modifier else Modifier.fillMaxWidth()
    val open: @Composable () -> Unit = {
        if (p.appointmentId != null) ShifaPrimaryButton(tr(Res.string.financesOpenAppointment), onOpenAppointment, full)
    }
    val receipt: @Composable () -> Unit = {
        if (state.offersDownload) {
            ShifaSecondaryButton(
                tr(Res.string.financesDownloadReceipt),
                onDownload,
                full,
                icon = Res.drawable.ic_download_16,
                loading = state.receiptBusy,
            )
        } else if (state.offersAddReceipt) {
            Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S4)) {
                ShifaSecondaryButton(
                    tr(Res.string.financesAddReceipt),
                    onAddReceipt,
                    full,
                    icon = Res.drawable.ic_upload_16,
                    enabled = state.addReceiptEnabled || state.receiptBusy, // busy draws the spinner
                    loading = state.receiptBusy,
                )
                Text(
                    tr(Res.string.financesReceiptHint),
                    style = ShifaTextStyles.caption(),
                    color = ShifaColors.Text.Secondary,
                )
            }
        }
    }
    val refund: @Composable () -> Unit = {
        if (state.offersRefund) {
            ShifaTertiaryButton(
                tr(Res.string.financesRefundPayment),
                onRefund,
                full,
                enabled = state.refundEnabled,
                destructive = true,
            )
        }
    }
    if (wide) {
        // Web (design B7): the receipt and the appointment on the right; Refund under them on the left (the dialog is
        // too narrow for all three on one line).
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(ShifaSize.S8),
        ) {
            receipt()
            open()
        }
        refund()
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S8)) {
            open()
            receipt()
            refund()
        }
    }
}

/** One fact of the sheet; left out when there is nothing to say. */
@Composable
private fun Fact(
    label: String,
    value: String?,
) {
    if (value.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShifaSize.S12)) {
        Text(
            label,
            Modifier.weight(LABEL_WEIGHT),
            style = ShifaTextStyles.metaSmall(),
            color = ShifaColors.Text.Secondary,
        )
        Text(value, Modifier.weight(1f), style = ShifaTextStyles.bodyText(), color = ShifaColors.Text.Primary)
    }
}

/** "−{amount} · {date}, {time} · {by} · {reason} · {route}", plus the status when the refund is not done. */
@Composable
private fun refundLine(
    r: RefundRow,
    zone: String?,
): String {
    val amount = moneyText(r.amountMinor, r.currency).let { if (r.currency == null) it else "−$it" }
    val reason =
        when (r.reasonCode) {
            "VISIT_CANCELLED" -> tr(Res.string.financesRefundReasonCancelled)
            "SERVICE_NOT_PROVIDED" -> tr(Res.string.financesRefundReasonNotProvided)
            "OVERCHARGE" -> tr(Res.string.financesRefundReasonOvercharge)
            "PATIENT_COMPLAINT" -> tr(Res.string.financesRefundReasonComplaint)
            "OTHER" -> tr(Res.string.other)
            else -> null // an unknown code is ignored (CONTRACT.md)
        }
    val route =
        when (r.route) {
            "CLINIC" -> tr(Res.string.financesRefundRouteClinic)
            "CARD" -> tr(Res.string.financesRefundRouteCard)
            else -> null
        }
    val status =
        when (r.status) {
            "REQUESTED", "IN_TRANSIT" -> tr(Res.string.financesRefundStateOnItsWay)
            "FAILED" -> tr(Res.string.financesRefundStateFailed)
            else -> null
        }
    return listOfNotNull(amount, at(r.createdAt, zone), r.byName, reason, route, status)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
}

private fun paidWhere(channel: String?): StringResource? =
    when (channel) {
        "APP" -> Res.string.financesPaidInApp
        "CLINIC" -> Res.string.financesPaidAtClinic
        else -> null
    }

/** "dd.MM.yyyy, HH:mm" in the clinic's [zone]; null when [iso] is no instant. */
private fun at(
    iso: String?,
    zone: String?,
): String? =
    PracticeClock.parseInstant(iso)?.let { PracticeClock(zone).local(it) }?.let {
        "${displayDate(it.date)}, ${displayTime(it.time)}"
    }

private const val LABEL_WEIGHT = 0.6f
private const val SKELETON_LINES = 6
