package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import org.jetbrains.compose.resources.StringResource
import shifa.doctor.ScopedViewModels
import shifa.doctor.data.api.IdempotencyKeys
import shifa.doctor.data.api.refusedForSure
import shifa.doctor.data.api.requestId
import shifa.doctor.data.api.toFailureReason
import shifa.doctor.data.api.toMoneyWriteMessage
import shifa.doctor.data.api.unsure
import shifa.doctor.data.calendar.CalendarRepository
import shifa.doctor.data.calendar.calendarRepository
import shifa.doctor.data.chat.fileSizeLabel
import shifa.doctor.data.documents.UploadFile
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.finance.financesRepository
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.ConfirmPaymentRequest
import shifa.doctor.data.model.PaymentConfirmed
import shifa.doctor.data.tracking.Tracker
import shifa.doctor.data.tracking.Tracking
import shifa.doctor.data.tracking.amountBucket
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.data.treatmentplans.TreatmentPlansRepository
import shifa.doctor.data.treatmentplans.treatmentPlansRepository
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.cancel
import shifa.doctor.generated.resources.close
import shifa.doctor.generated.resources.financesAlreadyConfirmed
import shifa.doctor.generated.resources.financesAmountError
import shifa.doctor.generated.resources.financesAmountPaid
import shifa.doctor.generated.resources.financesConfirmAmount
import shifa.doctor.generated.resources.financesConfirmFailed
import shifa.doctor.generated.resources.financesConfirmInfo
import shifa.doctor.generated.resources.financesConfirmTitle
import shifa.doctor.generated.resources.financesConfirmedNoRef
import shifa.doctor.generated.resources.financesHintTooEarly
import shifa.doctor.generated.resources.financesMethodError
import shifa.doctor.generated.resources.financesNotCollectedBody
import shifa.doctor.generated.resources.financesNotCollectedReasonError
import shifa.doctor.generated.resources.financesNotCollectedTitle
import shifa.doctor.generated.resources.financesNotConfirmable
import shifa.doctor.generated.resources.financesNoteLabel
import shifa.doctor.generated.resources.financesNoteOptional
import shifa.doctor.generated.resources.financesNoteRequired
import shifa.doctor.generated.resources.financesNoteRequiredNoPrice
import shifa.doctor.generated.resources.financesPaidWith
import shifa.doctor.generated.resources.financesReason
import shifa.doctor.generated.resources.financesReceiptHint
import shifa.doctor.generated.resources.financesReceiptLabel
import shifa.doctor.generated.resources.financesReceiptRemoveA11y
import shifa.doctor.generated.resources.financesReceiptUpload
import shifa.doctor.generated.resources.financesReferenceHint
import shifa.doctor.generated.resources.financesReferenceLabel
import shifa.doctor.generated.resources.financesServiceLabel
import shifa.doctor.generated.resources.financesServiceOption
import shifa.doctor.generated.resources.ic_upload_16
import shifa.doctor.generated.resources.ic_x_16
import shifa.doctor.generated.resources.offlineActionUnavailable
import shifa.doctor.generated.resources.retry
import shifa.doctor.generated.resources.saveFailed
import shifa.doctor.ui.clinic.PayMethod
import shifa.doctor.ui.clinic.priceText
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.emailcode.codeBanner
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.widgets.ShifaChip
import shifa.doctor.ui.widgets.ShifaDialogSheet
import shifa.doctor.ui.widgets.ShifaDocumentCard
import shifa.doctor.ui.widgets.ShifaDropdown
import shifa.doctor.ui.widgets.ShifaIconButton
import shifa.doctor.ui.widgets.ShifaIconButtonVariant
import shifa.doctor.ui.widgets.ShifaInputField
import shifa.doctor.ui.widgets.ShifaSettingsItem
import shifa.doctor.ui.widgets.ShifaSheetHost
import shifa.doctor.utils.DocumentKinds
import shifa.doctor.utils.DocumentPickerResult
import shifa.doctor.utils.Money
import shifa.doctor.utils.PracticeClock
import shifa.doctor.utils.displayDate
import shifa.doctor.utils.displayTime
import shifa.doctor.utils.displayTimeRange
import shifa.doctor.utils.rememberDocumentPickerLauncher
import shifa.doctor.utils.tr

/** What the confirm and not-collected sheets need to know about the visit. */
data class ConfirmTarget(
    val appointmentId: Long,
    val patientName: String?,
    val start: Instant?,
    val end: Instant?,
    val zone: String?, // the clinic's time zone
    val doctorId: Long?,
    val doctorName: String?,
    val serviceTitle: String?,
    val priceMinor: Long?, // the BOOKED price of the visit; null: unknown, the amount field starts empty
    val currency: String, // no default; an opener builds a target only for a visit whose currency is known
)

/** A service the payment can be confirmed for; [key] null = the booked service, else a plan-services `key`. */
data class ServiceChoice(
    val key: String?,
    val title: String,
    val priceMinor: Long?,
)

/** How a sheet ended on its own (a plain close is answered at once by the view model's `close()`). */
sealed interface SheetOutcome {
    /** [receiptForbidden]: the receipt upload got a 403; the opener reports the payment, then the no-access path. */
    data class Confirmed(
        val payment: PaymentConfirmed,
        val receiptForbidden: Boolean = false,
    ) : SheetOutcome

    /** 409 `PAYMENT_ALREADY_CONFIRMED`: another payment exists; never this sheet's success. */
    data class AlreadyPaid(
        val paymentRef: String?,
    ) : SheetOutcome

    data object Marked : SheetOutcome

    data object Forbidden : SheetOutcome
}

// The three desk methods (no "Other": the confirm route refuses it).
private val DESK_METHODS = listOf(PayMethod.Cash, PayMethod.Card, PayMethod.Transfer)

private const val AMOUNT_MAX = 20
private const val NOTE_MAX = 500
private const val REFERENCE_MAX = 64
private const val REASON_MAX = 300
private const val LABEL_AMOUNT_MAX = 15 // "100 000 000 UZS"

@Stable
data class ConfirmPaymentUiState(
    val target: ConfirmTarget,
    val services: List<ServiceChoice> = listOf(booked(target)), // starts with the booked service only
    val service: ServiceChoice = booked(target),
    val amount: String = target.priceMinor?.let { priceText(it, target.currency) }.orEmpty(), // as typed
    val method: PayMethod? = null,
    val note: String = "",
    val reference: String = "",
    val receipt: UploadFile? = null,
    val receiptError: StringResource? = null,
    val tried: Boolean = false,
    val busy: Boolean = false,
    val error: CodeBanner? = null,
    val noteNeeded: Boolean = false, // the server answered PAYMENT_NOTE_REQUIRED
    val tries: Int = 0, // Confirm pressed with something to fix: each brings the first error into view
    val unsure: Boolean = false, // unknown outcome: fields locked, only Retry and Close
    val outcome: SheetOutcome? = null,
) {
    val amountMinor: Long? get() = Money.parse(amount, target.currency)

    // Why the amount can't be sent: above the backend's cap, a fraction UZS has none of, or nothing above 0.
    val amountIssue: StringResource?
        get() =
            amountProblem(amount, amountMinor, target.currency)
                ?: Res.string.financesAmountError.takeIf { (amountMinor ?: 0) <= 0 }

    // D6: against the BOOKED price of the visit, whatever service is chosen now; only for an amount that can be sent
    // (an empty or 0 amount is its own error, not a reason for a note).
    val adjusted: Boolean
        get() = amountIssue == null && (noteNeeded || (target.priceMinor != null && amountMinor != target.priceMinor))
    val amountError: StringResource? get() = amountIssue.takeIf { tried }
    val methodError: Boolean get() = tried && method == null
    val noteError: Boolean get() = tried && adjusted && note.isBlank()
    val valid: Boolean get() = amountIssue == null && method != null && !(adjusted && note.isBlank())

    companion object {
        fun booked(target: ConfirmTarget) = ServiceChoice(null, target.serviceTitle.orEmpty(), target.priceMinor)
    }
}

/**
 * DOC-4 (section 4.6): one Idempotency-Key per open sheet, kept until the outcome is known. A lost answer locks the
 * sheet (every setter returns at once) with Retry (same body, same key) and Close; 409 `PAYMENT_ALREADY_CONFIRMED` is
 * another payment, never this sheet's success, and gets no receipt. A receipt is uploaded after the confirm, and its
 * failure never undoes the payment.
 */
class ConfirmPaymentViewModel(
    private val clinicId: Long,
    target: ConfirmTarget,
    private val source: String,
    private val repo: FinancesRepository = financesRepository,
    private val plans: TreatmentPlansRepository = treatmentPlansRepository,
    private val calendar: CalendarRepository = calendarRepository,
    private val tracker: Tracker = Tracking,
) : ViewModel() {
    private val _state = MutableStateFlow(ConfirmPaymentUiState(target))
    val state: StateFlow<ConfirmPaymentUiState> = _state.asStateFlow()
    private val keys = IdempotencyKeys()
    private var closed = false

    init {
        // A failed or empty read leaves the booked service only, silently.
        viewModelScope.launch {
            plans.planServices(clinicId, listOfNotNull(target.doctorId)).onSuccess { rows ->
                val more =
                    rows
                        .filter { it.active && it.currency == target.currency }
                        .map { ServiceChoice(it.key, it.title, it.defaultPriceMinor) }
                        // The same name and price as the booked line would read as a second "booked service".
                        .filterNot { it.title == target.serviceTitle && it.priceMinor == target.priceMinor }
                _state.update { it.copy(services = it.services + more) }
            }
        }
    }

    private fun edit(change: (ConfirmPaymentUiState) -> ConfirmPaymentUiState) =
        _state.update { s -> if (s.busy || s.unsure) s else change(s).copy(error = null) }

    /** A chosen service sets the amount to its price, as a convenience; the note rule stays on the booked price. */
    fun service(choice: ServiceChoice) =
        edit { s ->
            s.copy(service = choice, amount = choice.priceMinor?.let { priceText(it, s.target.currency) }.orEmpty())
        }

    /** Text with any other character is ignored, not stripped: stripping turns "-100" or "1e3" into another amount. */
    fun amount(text: String) {
        if (text.length <= AMOUNT_MAX && text.all { c -> c.isDigit() || c in " .," }) edit { it.copy(amount = text) }
    }

    fun method(m: PayMethod) = edit { it.copy(method = m) }

    fun note(text: String) = edit { it.copy(note = text.take(NOTE_MAX)) }

    fun reference(text: String) = edit { it.copy(reference = text.take(REFERENCE_MAX)) }

    fun pickReceipt(file: DocumentPickerResult) =
        edit { s ->
            val problem = receiptProblem(file)
            s.copy(receipt = if (problem == null) file.toReceipt() else s.receipt, receiptError = problem)
        }

    fun removeReceipt() = edit { it.copy(receipt = null, receiptError = null) }

    /**
     * Cancel or Close: null while a send runs (the sheet stays), else whether the outcome is unknown. After an unknown
     * outcome every list reads again and the visit's cached days are dropped before the opener takes over.
     */
    fun close(): Boolean? {
        val s = _state.value
        if (s.busy) return null
        closed = true // the intent ended: nothing more is sent from this sheet
        keys.done()
        if (s.unsure) {
            repo.touch()
            calendar.dropDaysAround(s.target.start)
        }
        return s.unsure
    }

    fun confirm() {
        val s = _state.value
        if (s.busy || s.outcome != null || closed) return
        if (!s.valid) {
            _state.update { it.copy(tried = true, tries = it.tries + 1) }
            return
        }
        val t = s.target
        val body =
            ConfirmPaymentRequest(
                amountMinor = s.amountMinor ?: return,
                method = s.method?.wire ?: return,
                currency = t.currency,
                note = s.note.trim().ifEmpty { null },
                reference = s.reference.trim().ifEmpty { null },
                serviceKey = s.service.key,
            )
        val method = body.method.lowercase()
        _state.update { it.copy(busy = true, tried = true, error = null) }
        viewModelScope.launch {
            repo.confirmPayment(clinicId, t.appointmentId, body, keys.current()).fold(
                { done ->
                    keys.done()
                    calendar.dropDaysAround(t.start)
                    tracker.track(
                        FinancesEvents.PaymentConfirmed(
                            source,
                            method,
                            amountBucket(body.amountMinor, t.currency),
                            s.adjusted,
                            s.receipt != null,
                            body.reference != null,
                        ),
                    )
                    // Saved: say so while the receipt uploads (up to the file timeout); the sheet stays locked.
                    if (s.receipt != null) {
                        val patient = listOf(t.patientName ?: "—")
                        val saved = CodeBanner(Res.string.financesConfirmedNoRef, false, args = patient)
                        _state.update { it.copy(error = saved) }
                    }
                    val upload = s.receipt?.let { attach(done.paymentRef, it) }
                    // A 403 is no access, not a failed upload to add again from History.
                    val forbidden = upload?.exceptionOrNull() is ApiException.Forbidden
                    _state.update {
                        it.copy(
                            outcome =
                                SheetOutcome.Confirmed(
                                    done.copy(receiptFailed = upload?.isFailure == true && !forbidden),
                                    receiptForbidden = forbidden,
                                ),
                        )
                    }
                },
                { e -> failed(e, method) },
            )
        }
    }

    private suspend fun attach(
        ref: String,
        file: UploadFile,
    ): Result<Unit> {
        if (ref.isBlank()) return Result.failure(IllegalStateException("no payment reference"))
        return repo.attachReceiptTracked(clinicId, ref, file, tracker, "confirm")
    }

    private fun failed(
        e: Throwable,
        method: String,
    ) {
        val t = _state.value.target
        // A code counts only on a sure refusal; anything that may have been saved is an unknown outcome first.
        val code = (e as? ApiException)?.code?.takeIf { e.refusedForSure }
        when {
            code == "PAYMENT_ALREADY_CONFIRMED" -> {
                // Another payment exists (a same-key retry would have had the stored 200): no receipt, no success.
                keys.done()
                calendar.dropDaysAround(t.start)
                repo.touch()
                _state.update { it.copy(busy = false, outcome = SheetOutcome.AlreadyPaid(e.paymentRef)) }
            }
            e is ApiException.Forbidden -> {
                keys.done()
                _state.update { it.copy(busy = false, outcome = SheetOutcome.Forbidden) }
            }
            code == "PAYMENT_NOTE_REQUIRED" -> {
                keys.done()
                _state.update { it.copy(busy = false, unsure = false, noteNeeded = true, tried = true) }
            }
            else -> {
                if (e.refusedForSure) keys.done()
                val text =
                    when (code) {
                        "PAYMENT_TOO_EARLY" -> Res.string.financesHintTooEarly
                        "PAYMENT_NOT_CONFIRMABLE" -> Res.string.financesNotConfirmable
                        else -> e.toMoneyWriteMessage(Res.string.financesConfirmFailed)
                    }
                if (code == "PAYMENT_TOO_EARLY" || code == "PAYMENT_NOT_CONFIRMABLE") repo.touch()
                _state.update {
                    it.copy(
                        busy = false,
                        unsure = e.unsure(it.unsure),
                        error = CodeBanner(text, requestId = e.requestId),
                    )
                }
            }
        }
        tracker.track(FinancesEvents.PaymentConfirmFailed(source, method, e.toFailureReason()))
    }
}

@Stable
data class NotCollectedUiState(
    val reason: String = "",
    val tried: Boolean = false,
    val busy: Boolean = false,
    val error: CodeBanner? = null,
    val outcome: SheetOutcome? = null,
) {
    val reasonError: Boolean get() = tried && reason.isBlank()
}

/** "Not collected" (section 4.7): a reason, no money, no key (a repeat returns the first mark). */
class NotCollectedViewModel(
    private val clinicId: Long,
    private val target: ConfirmTarget,
    private val source: String,
    private val repo: FinancesRepository = financesRepository,
    private val calendar: CalendarRepository = calendarRepository,
    private val tracker: Tracker = Tracking,
) : ViewModel() {
    private val _state = MutableStateFlow(NotCollectedUiState())
    val state: StateFlow<NotCollectedUiState> = _state.asStateFlow()

    fun reason(text: String) =
        _state.update {
            if (it.busy) {
                it
            } else {
                it.copy(
                    reason = text.take(REASON_MAX),
                    error = null,
                )
            }
        }

    fun send() {
        val s = _state.value
        if (s.busy || s.outcome != null) return
        if (s.reason.isBlank()) {
            _state.update { it.copy(tried = true) }
            return
        }
        _state.update { it.copy(busy = true, tried = true, error = null) }
        viewModelScope.launch {
            repo.notCollected(clinicId, target.appointmentId, s.reason.trim()).fold(
                {
                    calendar.dropDaysAround(target.start)
                    tracker.track(FinancesEvents.NotCollectedMarked(source))
                    _state.update { it.copy(busy = false, outcome = SheetOutcome.Marked) }
                },
                { e ->
                    tracker.track(FinancesEvents.NotCollectedFailed(source, e.toFailureReason()))
                    if (e is ApiException.Forbidden) {
                        _state.update { it.copy(busy = false, outcome = SheetOutcome.Forbidden) }
                        return@fold
                    }
                    val text =
                        when ((e as? ApiException)?.code) {
                            "PAYMENT_ALREADY_CONFIRMED" -> {
                                repo.touch()
                                calendar.dropDaysAround(target.start)
                                Res.string.financesAlreadyConfirmed
                            }
                            "PAYMENT_TOO_EARLY" -> Res.string.financesHintTooEarly
                            "PAYMENT_NOT_CONFIRMABLE" -> Res.string.financesNotConfirmable
                            // No money can be half-moved by a mark, so offline is said plainly.
                            else ->
                                if (e is ApiException.NetworkError) {
                                    Res.string.offlineActionUnavailable
                                } else {
                                    Res.string.saveFailed
                                }
                        }
                    _state.update { it.copy(busy = false, error = CodeBanner(text, requestId = e.requestId)) }
                },
            )
        }
    }
}

/** The confirm sheet's outcome to its opener; a receipt refused with 403 reports the payment first, then no access. */
internal fun SheetOutcome.deliver(
    onConfirmed: (PaymentConfirmed) -> Unit,
    onAlreadyPaid: (paymentRef: String?) -> Unit,
    onForbidden: () -> Unit,
) {
    when (this) {
        is SheetOutcome.Confirmed -> {
            onConfirmed(payment)
            if (receiptForbidden) onForbidden()
        }
        is SheetOutcome.AlreadyPaid -> onAlreadyPaid(paymentRef)
        SheetOutcome.Forbidden -> onForbidden()
        SheetOutcome.Marked -> Unit
    }
}

/** "Confirm payment" (DOC-4). [onClose] says whether it was closed after an unknown outcome. */
@Composable
internal fun ConfirmPaymentSheet(
    clinicId: Long,
    target: ConfirmTarget,
    source: String,
    onClose: (unknownOutcome: Boolean) -> Unit,
    onConfirmed: (PaymentConfirmed) -> Unit,
    onAlreadyPaid: (paymentRef: String?) -> Unit,
    onForbidden: () -> Unit,
) = ScopedViewModels {
    // Its own store: cleared (key, typed figures, receipt bytes) when the opener removes the sheet.
    val vm = viewModel { ConfirmPaymentViewModel(clinicId, target, source) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.outcome) { state.outcome?.deliver(onConfirmed, onAlreadyPaid, onForbidden) }
    val pick = rememberDocumentPickerLauncher(DocumentKinds.ChatAttachment) { file -> file?.let(vm::pickReceipt) }
    val close = { vm.close()?.let(onClose) ?: Unit }
    ShifaSheetHost(close, confirmHide = { !state.busy }) {
        ConfirmPaymentContent(
            state,
            ConfirmPaymentActions(
                vm::service,
                vm::amount,
                vm::method,
                vm::note,
                vm::reference,
                pick,
                vm::removeReceipt,
                vm::confirm,
                close,
            ),
        )
    }
}

/** The confirm sheet's callbacks; the defaults do nothing (previews). */
internal class ConfirmPaymentActions(
    val service: (ServiceChoice) -> Unit = {},
    val amount: (String) -> Unit = {},
    val method: (PayMethod) -> Unit = {},
    val note: (String) -> Unit = {},
    val reference: (String) -> Unit = {},
    val pickReceipt: () -> Unit = {},
    val removeReceipt: () -> Unit = {},
    val confirm: () -> Unit = {},
    val close: () -> Unit = {},
)

/** "{patient} · {day}, {time range} · {doctor}" in the clinic's zone; missing parts are left out. */
internal fun visitLine(t: ConfirmTarget): String {
    val clock = PracticeClock(t.zone)
    val time =
        t.start?.let { start ->
            val s = clock.local(start)
            val range = t.end?.let { displayTimeRange(s.time, clock.local(it).time) } ?: displayTime(s.time)
            "${displayDate(s.date)}, $range"
        }
    return listOfNotNull(t.patientName, time, t.doctorName).joinToString(" · ")
}

@Composable
private fun serviceText(
    s: ServiceChoice,
    currency: String,
): String {
    val name = s.title.ifBlank { "—" }
    return s.priceMinor?.let { tr(Res.string.financesServiceOption, name, Money.format(it, currency)) } ?: name
}

@Composable
private fun FieldError(text: String) = Text(text, style = ShifaTextStyles.metaSmall(), color = ShifaColors.Text.Error)

@Composable
private fun FieldLabel(text: String) =
    Text(text, style = ShifaTextStyles.kpiLabel(), color = ShifaColors.Text.Secondary)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConfirmPaymentContent(
    state: ConfirmPaymentUiState,
    actions: ConfirmPaymentActions,
) {
    val t = state.target
    // After a lost answer only Retry (the same body, the same key) and Close.
    val editable = !state.busy && !state.unsure
    // The banner (outcome unknown, saved, failed) and the first field error are brought into view: the body scrolls
    // under fixed buttons, so they can be above the fold (as Services' price errors).
    val banner = remember { BringIntoViewRequester() }
    val amountView = remember { BringIntoViewRequester() }
    val methodView = remember { BringIntoViewRequester() }
    val noteView = remember { BringIntoViewRequester() }
    LaunchedEffect(state.error) { if (state.error != null) inView(banner) }
    val firstError =
        when {
            state.amountError != null -> amountView
            state.methodError -> methodView
            state.noteError -> noteView
            else -> null
        }
    // On each Confirm with something to fix and on the server's "note required", not while an edit brings an error up
    // (that would scroll away from the field being typed).
    LaunchedEffect(state.tries, state.noteNeeded) { if (state.tried) firstError?.let { inView(it) } }
    ShifaDialogSheet(
        tr(Res.string.financesConfirmTitle),
        when {
            state.unsure -> tr(Res.string.retry)
            // "Confirm 300 000 UZS" while the amount can be sent (two lines in the centred dialog's half-width button).
            // ponytail: a longer amount than LABEL_AMOUNT_MAX characters can't wrap (no-break spaces) and could be cut
            // in that button at a large font; it keeps "Confirm payment". Measure the text if bigger amounts matter.
            state.amountIssue == null ->
                Money
                    .format(state.amountMinor ?: 0, t.currency)
                    .takeIf { it.length <= LABEL_AMOUNT_MAX }
                    ?.let { tr(Res.string.financesConfirmAmount, it) } ?: tr(Res.string.financesConfirmTitle)
            else -> tr(Res.string.financesConfirmTitle)
        },
        actions.confirm,
        body = visitLine(t),
        cancelText = tr(if (state.unsure) Res.string.close else Res.string.cancel),
        onCancel = actions.close,
        confirmLoading = state.busy,
        confirmMaxLines = 2,
    ) {
        state.error?.let { e -> codeBanner(e)?.let { Box(Modifier.bringIntoViewRequester(banner)) { it() } } }
        var open by remember { mutableStateOf(false) }
        ShifaDropdown(
            tr(Res.string.financesServiceLabel),
            state.services.map { serviceText(it, t.currency) },
            serviceText(state.service, t.currency),
            { i ->
                open = false
                state.services.getOrNull(i)?.let(actions.service)
            },
            open,
            { open = it && editable },
            Modifier.fillMaxWidth(),
        )
        ShifaInputField(
            state.amount,
            actions.amount,
            tr(Res.string.financesAmountPaid, t.currency),
            Modifier.fillMaxWidth().bringIntoViewRequester(amountView),
            supportingText = state.amountError?.let { tr(it) },
            isError = state.amountError != null,
            enabled = editable,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        Column(Modifier.bringIntoViewRequester(methodView), verticalArrangement = Arrangement.spacedBy(ShifaSize.S6)) {
            FieldLabel(tr(Res.string.financesPaidWith))
            // Wrapped, not scrolled: a long Russian chip ("Банковский перевод") is never cut at the edge (D2).
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ShifaSize.S6),
                verticalArrangement = Arrangement.spacedBy(ShifaSize.S6),
            ) {
                DESK_METHODS.forEach {
                        m ->
                    ShifaChip(deskMethodLabel(m.wire), state.method == m, { actions.method(m) })
                }
            }
            if (state.methodError) FieldError(tr(Res.string.financesMethodError))
        }
        Column(Modifier.bringIntoViewRequester(noteView), verticalArrangement = Arrangement.spacedBy(ShifaSize.S6)) {
            ShifaInputField(
                state.note,
                actions.note,
                tr(if (state.adjusted) Res.string.financesNoteLabel else Res.string.financesNoteOptional),
                Modifier.fillMaxWidth(),
                isError = state.noteError,
                enabled = editable,
                multiline = true,
            )
            // Not the field's supporting text: that is one line, and this helper needs two.
            if (state.adjusted) {
                val booked = t.priceMinor?.let { Money.format(it, t.currency) }
                val helper = booked?.let { tr(Res.string.financesNoteRequired, it) }
                Text(
                    helper ?: tr(Res.string.financesNoteRequiredNoPrice),
                    style = ShifaTextStyles.metaSmall(),
                    color = if (state.noteError) ShifaColors.Text.Error else ShifaColors.Text.Secondary,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Xs)) {
            ShifaInputField(
                state.reference,
                actions.reference,
                tr(Res.string.financesReferenceLabel),
                Modifier.fillMaxWidth(),
                enabled = editable,
            )
            // Not the field's supporting text: that is one line, and a phone needs two for this helper.
            Text(
                tr(Res.string.financesReferenceHint),
                Modifier.padding(horizontal = ShifaSpacing.Inset.Sm),
                style = ShifaTextStyles.caption(),
                color = ShifaColors.Text.Primary,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S6)) {
            FieldLabel(tr(Res.string.financesReceiptLabel))
            val file = state.receipt
            if (file == null) {
                ShifaSettingsItem(
                    tr(Res.string.financesReceiptUpload),
                    { if (editable) actions.pickReceipt() },
                    icon = Res.drawable.ic_upload_16,
                    subtitle = tr(Res.string.financesReceiptHint),
                    divider = false,
                )
            } else {
                ShifaDocumentCard(
                    file.fileName,
                    fileSizeLabel(file.bytes.size.toLong()),
                    pdf = file.mime == "application/pdf",
                    trailing = {
                        ShifaIconButton(
                            Res.drawable.ic_x_16,
                            tr(Res.string.financesReceiptRemoveA11y, file.fileName),
                            actions.removeReceipt,
                            variant = ShifaIconButtonVariant.Ghost,
                            enabled = editable,
                        )
                    },
                )
            }
            state.receiptError?.let { FieldError(tr(it)) }
        }
        InfoNote(tr(Res.string.financesConfirmInfo))
    }
}

// After the frame that lays the message out, so all of it comes into view.
internal suspend fun inView(r: BringIntoViewRequester) {
    withFrameNanos {}
    r.bringIntoView()
}

/** "Mark as not collected" (DOC-4): a reason, no money. */
@Composable
internal fun NotCollectedSheet(
    clinicId: Long,
    target: ConfirmTarget,
    source: String,
    onClose: () -> Unit,
    onDone: () -> Unit,
    onForbidden: () -> Unit,
) = ScopedViewModels {
    val vm = viewModel { NotCollectedViewModel(clinicId, target, source) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.outcome) {
        when (state.outcome) {
            SheetOutcome.Marked -> onDone()
            SheetOutcome.Forbidden -> onForbidden()
            else -> Unit
        }
    }
    val close = { if (!vm.state.value.busy) onClose() }
    ShifaSheetHost(close, confirmHide = { !state.busy }) {
        NotCollectedContent(state, target, vm::reason, vm::send, close)
    }
}

@Composable
internal fun NotCollectedContent(
    state: NotCollectedUiState,
    target: ConfirmTarget,
    onReason: (String) -> Unit,
    onSend: () -> Unit,
    onClose: () -> Unit,
) = ShifaDialogSheet(
    tr(Res.string.financesNotCollectedTitle),
    tr(Res.string.financesNotCollectedTitle),
    onSend,
    body =
        listOf(
            visitLine(target),
            tr(Res.string.financesNotCollectedBody),
        ).filter { it.isNotEmpty() }.joinToString("\n"),
    cancelText = tr(Res.string.cancel),
    onCancel = onClose,
    confirmLoading = state.busy,
) {
    state.error?.let { e -> codeBanner(e)?.let { it() } }
    ShifaInputField(
        state.reason,
        onReason,
        tr(Res.string.financesReason),
        Modifier.fillMaxWidth(),
        supportingText = if (state.reasonError) tr(Res.string.financesNotCollectedReasonError) else null,
        isError = state.reasonError,
        enabled = !state.busy,
        multiline = true,
    )
}
