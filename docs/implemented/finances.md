# Finances

Built 2026-12-22 on `feature/finances-approvals`, which starts from the tip of `fix/finance-write-safety` (DOC-1, see
`clinic.md` and `visits.md`). Plan: `FINANCES_ROADMAP_2026-12-22/exec/doctor-app.md` (outside the repo), packages
DOC-2 to DOC-13; owner decisions D1 to D19 in its `DECISIONS.md`. Design: the canvas module `DaFinance` (page "Doctor
App", row "10 · Finances"). It is not vendored in `docs/design/`, and it has no loading, error or no-access states:
those below are "not in the design".

Code: `ui/finances/` (page, tabs, sheets), `data/finance/FinancesRepository.kt`, `data/model/FinancesModels.kt`,
`data/tracking/events/FinancesEvents.kt`, `data/debug/DemoFinances.kt`. API shapes: `docs/kmp-spec/15-api-reference.md`
§2.14. Backend state: `docs/backend-improvements.md` BE-45 to BE-47.

## Who sees it

- **Gate:** the server's `canAccessFinances` on a `GET /me/clinics` row (clinic OWNER or CLINIC_ADMIN). Nothing else:
  not the account type (a clinic-staff account that is a clinic admin gets it too), not the plan (D13). Absent on an
  older backend = false, so the tab stays hidden.
- **Which clinic:** `ClinicsState.financeClinic`, the selected clinic when it allows access, else the first that does.
  A link that names a clinic (from an appointment) opens that clinic, or the no-access state when it gives none. There
  is no clinic switcher inside Finances.
- **Confirming a payment** is wider: OWNER, CLINIC_ADMIN and RECEPTIONIST (D3), from the appointment panel. The panel
  follows the row's `canConfirmPayment` and `MyClinic.canConfirmPayments`; a receptionist never opens Finances.
- Shell placement, badge and web address: `shell.md`, "Finances tab".

## DOC-2 · Foundation: page, tabs, models, demo

- **Page** (`FinancesScreen.kt`, `FinancesViewModel`): `ShifaPageToolbar` "Finances" with the subtitle "{clinic} ·
  Admins only", then `UnderlineTabs` Insights, Approvals (with a count from the page's own `GET …/approvals/count`
  for the clinic it shows) and History. The first tab is Approvals when something waits, else Insights; a tap or a link
  before the count decides instead. Revenue, payouts, statements and Export are not built (`DECISIONS.md` §3).
- **No access** (`financesNoAccessTitle` / `Body`, "Back to Home"): when the user has no finance clinic, or when any
  finance route answers 403. A 403 also reads `me/clinics` again.
- **Links in** (`FinancesFocus.pending`, `FinancesTarget`): `Payment(ref, clinicId)` opens History on that payment;
  `Approval(id, clinicId)` opens Approvals focused on a visit. The shell opens the tab at its root; the page takes the
  target; the tab tells the page which target it took (`FinancesHost.focusTaken`), so the same link works again later.
- **Shared pieces** (`FinancesLabels.kt`): `payRef` (`#PAY-12`), channel, method and status labels ("Payment confirmed"
  for a paid clinic line), `totalsText` and `collectedText` (one amount per currency, joined by " · ", never added),
  `moneyText` ("—" without a currency), `compactText` ("150K UZS"), `receiptProblem` (PDF, JPG or PNG, 10 MB at most),
  `toReceipt`, `InfoNote` (the neutral note: `ShifaBanner` has no info type) and `doctorOptions` (the doctor filter from
  `GET clinics/{c}/members`, members with a doctor profile, by name).
- **Kit:** `DataTable` gained sortable headers (`TableColumn.sortKey` / `sortLabel`, `TableSort`, `onSort`) and a
  selected row; `Money.compact`; `CalendarRepository.dropDaysAround` (drops the cached days around a visit after a
  payment write, so no old row with "Approve payment" can come back).
- **Errors:** `ApiError` / `ApiException` read the 409 body's `paymentRef`. A route the backend lacks (404 or 405,
  `endpointMissing`) shows "This part of Finances isn't available yet." with Retry; the count reads 0.
- **Demo** (`DemoFinances`, answered before the old `clinics/1/finance/` handler): six visits to approve (one of them
  the colleague calendar's visit 202, today 10:30), payments PAY-101 to PAY-114 plus every confirm of the session,
  details with `events`, refunds, receipts (a small PDF) and Insights computed from the same payments with the
  backend's bucket rule. One currency, UZS. A demo confirm also lands in the old Clinic › Finance › Payments list and
  its dashboard total (D2: one ledger). The demo clinic sends `canAccessFinances` and `canConfirmPayments`.
- **Strings:** 159 new keys in en, ru and uz (`docs/kmp-spec/strings/`) and seven plurals; DOC-1's six keys are on
  the fix branch.

## DOC-3 · Approvals

`FinancesApprovals.kt`. Pay-in-clinic visits that wait for "Mark as paid".

- Filter chips All, Today, Upcoming, Overdue with the server's `counts`; search (patient, patient ID or service, read
  400 ms after the last key); doctor and service dropdowns from the answer's own `doctors` and `services`; "Clear
  filters". Chips and dropdowns do nothing while a read runs.
- Groups from the server: one Overdue group, Today, then one per day (Tomorrow or the date). Each header prints
  "{count} · {sum}" with the sum per currency. A table per group when wide, cards on a phone. 50 rows per call, "Load
  more".
- A row shows the patient with `ID #{id}`, the visit time in the clinic's zone, doctor, service, price and a hint
  ("Visit on {date} · not marked as paid", "Visit ended · …", or "Can be marked as paid from the visit day" for a
  future visit). "Mark as paid" and "Not collected" (in the row's menu) only when the server's `canConfirm` is true,
  the currency is known and the visit is not unverified. The row opens the appointment panel.
- "Confirmed today": the clinic's desk confirmations since the start of the day, with count and totals per currency,
  each linking to its payment in History.
- Notes: the truncated line (more than 2 000 open visits), the focus line of a link.
- After a confirm: a success banner "Payment confirmed · {ref} for {patient}" with "View in History". After a 409
  `PAYMENT_ALREADY_CONFIRMED`: a warning "This visit is already marked as paid ({ref})", the link only when a reference
  came. A failed receipt upload: the warning `financesReceiptNotUploaded`.
- Empty: "All caught up" without filters, "Nothing here" with "Clear filters" when filters are set.
- Every confirm, mark or closed sheet anywhere reads page 0 again (`FinancesRepository.changed`).

## DOC-4 · Confirm payment and Not collected

`ConfirmPaymentSheet.kt`. Opened from Approvals and from the appointment panel (`source` says which).

- **Confirm:** the visit line, service (the booked one first, then the clinic's plan services for that doctor from
  `GET treatment-plans/plan-services`; a failed read leaves the booked one only), amount (digits only; a chosen service
  sets it to its price), method chips Cash, Card (terminal), Bank transfer, note, reference (64 characters)
  and an optional receipt file. The note is required when the amount differs from the visit's **booked** price,
  whatever service is chosen (D6). `serviceKey` is the plan-services `key`, sent unchanged; null keeps the booked
  service.
- The receipt is uploaded after the confirm, in its own call. A failed upload never undoes the payment: the opener
  shows a warning.
- **Not collected:** a required reason (300 characters), no money, no key. Offline says `offlineActionUnavailable`.
  A 409 keeps the sheet open with its text; `PAYMENT_ALREADY_CONFIRMED` there also drops the cached days and reads
  Finances again.
- Refusals by code: `PAYMENT_NOTE_REQUIRED` (the note field's error), `PAYMENT_TOO_EARLY`, `PAYMENT_NOT_CONFIRMABLE`
  (their texts; the opener reads again), 403 (no access), `PAYMENT_ALREADY_CONFIRMED` (closes as "already paid", see
  below), anything else the general failure text with the request id.

## DOC-5 · Appointment panel and calendar chip

See `calendar.md`, "Finances in the appointment panel and the chip".

## DOC-6 · History

`FinancesHistory.kt`. Every payment of the clinic, in the app or at the clinic.

- Search (patient, payment ID or service; 400 ms), channel (In app, At the clinic), status (Paid, Partly refunded,
  Refunded), doctor, period (All time, This month, Last 30 days, Last 3 months, Last 6 months). Filtering, sorting and
  paging are the server's. 12 rows per page when wide, 8 on a phone; a filter change goes back to page 1.
- Wide: a table with sortable headers (ID, patient, appointment, service, amount, channel, status; amount and ID start
  descending, the others ascending). Phone: cards with `#PAY-n` and the status, patient and amount, "{service} ·
  {paid date and time}", the channel. A row whose appointment was deleted prints "—" and still opens.
- Footer: the server's range, count and collected sum per currency over the whole filtered set ("1–12 of 37 payments ·
  9 050 000 UZS collected"), and the pager.
- A link to a payment searches for that reference with the other filters cleared, highlights the row and opens its
  detail; "Show all payments" ends the focus.
- States: "No payments yet" (no filters), "No payments found" with "Clear filters", skeletons, read errors with Retry.

## DOC-7 · Payment detail and receipt

`PaymentDetailSheet.kt`. A sheet over History.

- Facts: amount, status, "Paid in the app" (provider name) or "Paid at the clinic" (method) with the paid time in
  the clinic's zone, patient, visit time, service, doctor, "Confirmed by", reference, note, the refunds ("−{amount} · {date} · {by} ·
  {reason} · {route}") and the receipt file.
- Actions: "Download receipt" when a receipt exists (saved through the platform's file saver, "Saved as {name}");
  "Add receipt" on a clinic payment (`canAttachReceipt`); "Open appointment" (the panel, looked up on the visit's day:
  `OpenAppointment.kt`); "Refund payment" when the payment lists a route, something is left and the currency is known.
- Every showing starts with Refund and Add receipt off (`stale`) until one read of the payment succeeded. A failed
  later read keeps the payment on screen with Retry. 404: "This payment wasn't found."

## DOC-8 · Charts

`ui/widgets/ShifaCharts.kt`: `ShifaBarChart` (plain or stacked, tap selects a bar), `ShifaBarList` (a row with a split
bar; a row with no parts has no bar), `ShifaDonut`, `ShifaHeatMap`, `ChartLegend`. Hand-drawn `Canvas`, no chart
library. Only drawing geometry is computed (`barFractions`, `donutSweeps`, `heatAlpha`).

## DOC-9 · Insights

`FinancesInsights.kt`. Collected money over a period, one currency per answer.

- Filters: period (Last 30 days, This month, Last 3 months (default), Last 6 months), doctor, channel chips (All
  payments, In app, At the clinic), and a currency dropdown only when the server lists `otherCurrencies`.
- Four KPI tiles (two columns on a phone, four when wide): Collected (with the change against the previous period and
  the note `financesKpiRefundNote`), In app, At the clinic (each with its share and payment count), To approve (the
  entry of the answer's currency with its own count; other currencies on a second line). Amounts are compact with the
  code ("150K UZS"); screen readers hear the full amount.
- Five cards: Collected over time (stacked bars, app and clinic, by week or by month; a tapped bar shows its sum),
  By service (bar list, an "Other" row without a bar), By doctor (donut, "Other" slice), When paid visits happen (heat
  map Monday to Saturday, Sunday only when it has a cell, with "Busiest: {day}, {from}–{to}") and In the app or at the
  clinic (donut). A card without data says "No payments in this period" or "No paid visits yet".
- Every figure, share and change is the server's. A failed read for other filters drops the old figures.

## DOC-10 · Refund (clinic route)

`RefundStep.kt`. A step inside the payment sheet.

- "Already refunded" and "Can be refunded"; the amount field (full width, above the slider); the slider and quick
  chips as shares of what is left; "Refund to": "Returned at the clinic", and "Back to the patient's card" shown
  disabled with "Not available for this payment" unless the payment lists `CARD`; an optional reason (Visit cancelled,
  Service not provided, Charged too much, Patient complaint, Other); a warning that names the amount to hand back.
- Only the clinic route is sent; no currency and no note in the request. After 201 the detail is read again.
- 409 `CONFLICT` (refunded meanwhile): the payment is read again inside the step and the amount comes down to what is
  left ("You can refund up to {amount}"). 403: no access.
- `OptionItem` gained `enabled` (a disabled route is shown but not tappable).

## DOC-11 · Optional service when booking

See `calendar.md`, "Finances: a service when booking".

## DOC-13 · Booked service already paid

See `visits.md`, "DOC-13 · The booked service is already paid".

## Money writes and states (section 3 of the plan)

- **One key per intent.** Confirm and refund send `Idempotency-Key` (`IdempotencyKeys`, DOC-1). The key is made at the
  first send and kept until the outcome is known. Not collected and the receipt upload send none.
- **Unknown outcome** (no answer, a timeout, a 5xx, `IDEMPOTENCY_IN_PROGRESS`, `IDEMPOTENCY_KEY_REUSED`): the sheet or
  step stays open, its fields are locked, only Retry (same body, same key) and Close remain. Text:
  `paymentOutcomeUnknown` or `paymentStillProcessing`. No text says "not saved".
- **After that Close**, the money actions of that visit or payment stay off until one read of it succeeded: Approvals
  `unverified` (visit ids), panel `paymentUnverified` (with "We couldn't check this visit's payment…" and Retry),
  payment detail `stale`. A failed read keeps them off with Retry. Every Finances list and the badge read again.
  The visit lock is one set for Approvals, the panel and the visit screen (`unverifiedPayments`); a plan's desk payment
  lock is one set for the ledger and the plan's detail (`unverifiedPlans`). The refund step's store sits above its
  sheet host, so a web resize across 560 (tray ↔ dialog) keeps its key and its lock. A refund, or its Close after a
  lost answer, drops the visit's cached calendar days, as a confirm does.
- **A sure refusal** (a plain 4xx other than 429): nothing was written, the key goes, the fields stay editable. A 429
  keeps the key, and after a lost answer it keeps the lock too (the limit can come before the server looked at the key).
- **409 `PAYMENT_ALREADY_CONFIRMED` is not a success.** Another payment exists (a colleague's, an earlier one, an
  online one). The sheet closes, the cached days are dropped, Finances reads again, the opener shows a warning. No
  success text, no `finances_payment_confirmed` event, no receipt upload.
- **First load:** skeletons. **Reload:** old rows stay, filters do nothing while the read runs. **Read error:** an
  error banner with the request id and Retry over the rows, or `ShifaLoadError` when nothing is shown yet.

## Rules 13 to 17 of the plan, as built

13. **Locked** means the view model's setters return at once while a send runs or the outcome is unknown. No widget
    gained an `enabled` parameter for it.
14. **After an unknown outcome** every money action on that item waits for one successful read (above).
15. **Currency** is `String? = null` in every new model, never defaulted to UZS. No currency: the amount prints "—",
    and the visit cannot be confirmed, the payment cannot be refunded.
16. **Counts are `Long`** in models and state; `.toInt()` only where a plural or a badge is drawn.
17. **The code wins** over the plan; the differences are listed below.

## Analytics

`FinancesEvents`: 15 events (tab, no access, approvals filter, confirm and its failure, not collected and its failure,
receipt and its failure, payment opened, history filter and sort, refund and its failure, insights filter). Amounts go
only as `amount_bucket`. Screens `finances`, `finances_insights`, `finances_approvals`, `finances_history`.
`appointment_booked` gained `with_service`. Catalogue: `docs/posthog/05-event-catalogue.md`.

## What was left out, or differs from the design and the plan

- Not built in this run: refund back to the card (the route is shown disabled), the provider's own receipt for app
  payments (an app payment has no Download), Revenue, payouts, statements, CSV export, the design's removable filter
  chips (replaced by "Clear filters"), "You're confirming it as {name}". The patient app's side is its own work.
- The refund amount field sits above the slider at full width, not in the slider's value slot (a sum like "1 500 000"
  does not fit there). For UZS a refund is typed in whole sums; typing exactly the whole sums that are left refunds
  everything left, tiyin included. The slider's step is 1 000 sums (100 sums below a 100 000-sum payment) for UZS and
  one whole unit for other currencies.
- The KPI card's note (Insights, Collected) is not cut to three lines: it explains the figure, and the limit cut it
  off on phones.
- A payment without a doctor name shows "—" in the Insights doctor chart.
- Opening the same payment or visit link twice works: the page forgets a link once a tab took it.
- The Approvals focus link (`FinancesTarget.Approval`) is built and tested, but nothing in the app sends one in this
  version ("Approve payment" opens the confirm sheet in the panel itself).
- The unknown-outcome lock of the panel's payment buttons lives in memory only (`unverifiedVisits`); an app restart
  forgets it. The server still refuses a second payment with 409.
- The History card's date on phones is the paid time, not the visit's time.
- The booked-service note of the visit cannot be seen in demo mode: demo visits carry no payment reference.
- Demo only: the demo's "Consultation" service has a USD price (20.00 USD) for location 1, so the booking form
  previews 20.00 USD while the demo backend records 150 000 UZS (it prices bookings in UZS only).
- The ru and uz texts of the new strings are not reviewed by a native speaker (plan O16).
- A doctor who left the clinic cannot be chosen in the History and Insights doctor filters (the roster lists today's
  members); their payments still show unfiltered (plan O19).

## Owner decisions of 2026-12-23 (the user's calls)

- **Refund owed is shown.** `Refund owed` (`financesRefundOwed`) in the warning tone: on the calendar row and in the
  appointment panel from the visit's `refundRequired`; on History rows (beside the channel on a phone, under the status
  in the wide table) and beside the status in the payment detail from the payment's `refundDue`. The way to the refund
  is "To payment" and the detail's "Refund payment". The backend leaves cancelled visits out of the calendar, so a paid
  visit that was cancelled shows the label in Finances, not on a calendar row. Not in the design.
- **One period order** for History and Insights (`periods` in `FinancesLabels.kt`), shortest first: This month, Last 30
  days, 3 months, 6 months; History ends with All time. Defaults unchanged (History: all, Insights: 3 months).
- **The change figure on the Collected tile is empty**, never 0 %, when nothing was collected before or the change is
  beyond ±999 % (`deltaPercent` null).
- **A full UZS refund includes the tiyin** (unchanged; `RefundViewModelTest` pins the request).
- **Approve payment from every way a visit opens.** Calendar, clinic schedule, Home, notifications and Finances open the
  panel on a cached calendar row, which carries the server's payment facts. A row built without them (a plan's visit)
  makes the panel read `GET appointments/{id}` and merge the payment fields. The visit screen offers "Approve payment"
  with the same sheet, also on a completed visit; after an unknown outcome it shows the panel's warning with Retry
  (`unverifiedPayments` is shared by both). The server still decides: no role, status or date rule in the app.
- Screenshots: `RefundOwed_history`, `RefundOwed_historyWide`, `RefundOwed_detail`, `Calendar_refundOwed`,
  `Calendar_refundOwedDetails`, `Calendar_appointmentPanelRefundOwed`, `Visit_approvePayment`.

## Final fix round (2026-12-23)

- "Full" and 100 % refund exactly what is left (`allLeft`), so less than one sum can be refunded too. The amount is
  checked as typed; the button names an amount only when it can be refunded and is off otherwise.
- A count read after a write never picks the first tab (it could drop an open confirm sheet and its upload).
- An empty receipt file is refused (`financesReceiptWrongType`), as the backend would.
- Approvals chips show counts only once a read has answered. Patient ids print as `P-00012` (`patientDisplayId`).
- Insights: a null share prints only the count; In app and At the clinic use `ic_card_22` and `ic_clinic_22` (the
  board's card and clinic icons); the other currencies on To approve read "Other currencies: …"
  (`financesToApproveOther`); the heat map draws every hour from the first to the last.
- The panel's "Refund owed" sits beside the payment chip. A disabled input with a value keeps its label (kit,
  `ShifaInputField`), so the locked confirm sheet still says what the amount is.
- Batch 3 (FIN-D3, interaction and web run):
  - **Results in view.** The confirm and refund sheets bring their banner (outcome unknown, failed, saved) and the
    confirm sheet its first field error into view. Approvals scrolls to the top when a result banner or a read error
    appears; the payment detail and the appointment panel scroll back to theirs (as `SectionBanner`).
  - **Feedback.** A confirm with a receipt says "Payment confirmed for {patient}" while the upload runs (the lock and
    the order stay). The row whose visit is being looked up is dimmed (Approvals, History; `FinancesUiState.opening`
    is its id). The page keeps its skeleton until the first count answered (`tabReady`), so it never opens on
    Approvals and jumps to Insights. Retry after a lost answer (panel, visit) runs once at a time, its link is off
    meanwhile, and a failed check says so. A panel whose visit read failed (a plan's visit) says so with Retry, and
    still shows no payment action.
  - **Approvals.** Rows and groups are keyed. A failed "Load more" shows its error at the end and keeps the button as
    its retry. Row dates use the confirm sheet's form (23.12.2026); a later day's group header keeps the long date.
  - **Lists.** History's next page starts at the top; a re-tap of the Finances tab scrolls Approvals, History and
    Insights to the top (`rememberRootListState` / `rememberRootScrollState`). History's phone cards use `pressable`.
  - **Wide tables.** Approvals: the action column is wider and "Mark as paid" may take two lines (kit:
    `ShifaPrimaryButton(maxLines)`, default 1); service names wrap. History: the status column fits "Оплата
    подтверждена"; service and the channel's second line wrap. Goldens `Approvals_listWideRu`, `History_listWideRu`.
  - **Amounts.** Both amount fields refuse more than the backend's cap (10^15 minor units, `AMOUNT_CAP_MINOR`) with
    `financesAmountTooLarge`, and a UZS fraction with `financesAmountWholeSums`; 0 no longer asks for a note too.
    `Money.compact` gained the trillion step ("10T").
  - **Refund step.** The system Back, the browser's Back, Esc and a scrim tap are the step's own Back (which keeps the
    lock after a lost answer). The hand-over warning and the field's error line keep their space, so the sheet does not
    change height while the amount is typed.
  - **Keyboard (web).** Tab leaves a multi-line field (kit `ShifaInputField`, every multi-line field of the app); Esc
    closes a sheet from inside any of its fields (kit `ShifaSheetHost`: a text field's keys never reach the platform's
    Back on the web). Keys pressed while the page's body has the focus (after a field's hidden input went) go back to
    the app (`main.kt` `keepKeysInApp`): Tab, Enter, Space, Esc and the arrows. Not checked in a browser.
  - **Kit.** `ShifaDialogSheet`'s Cancel is off while its confirm sends. The Reference helper wraps on a phone.
    `longDate` puts the month after the day in the genitive in Russian ("20 декабря 2026", every screen).
  - FIN-D4: an amount and a table header stay on one line (kit `DataTable` headers: one line, cut at the end); the
    price columns are sized for "300 000 UZS" at 840 (goldens `Approvals_listMidRu`, `History_listMid`); the
    two-line button breaks only between words, else it is one line cut at its end. `DataTable(dimmed)` dims the row
    being opened. While a visit is looked up, no confirm, not-collected or payment sheet opens (the panel opening over
    the page would drop it mid-send).
  - Left for the owner: the pull-to-refresh indicator stuck after a mouse-wheel scroll is Material 3's (it settles
    only on a fling, which a wheel never sends) and every list of the app has it; the wide calendar grid shows no
    payment state for any visit, so no "Refund owed" there either; the tab badge (visits up to today) and the "All"
    chip (upcoming too) are two counts by the contract. The wide tables fit Russian at 1440; at 768–1100 (rail,
    sidebar) the one-line status badge and the two-line button can still be cut.

## Owner decisions of 2026-12-24: lists and wording (FIN-D5a, the user's call)

These replace what DOC-3, DOC-4 and DOC-6 above and the `DaFinance` board show.

- **Cards below 1100.** Approvals and History draw their table only when their content area is at least 1100 wide
  (`ShifaBreakpoint.Sidebar`, measured with `BoxWithConstraints`); narrower, the phone's cards, one column at full
  width (there was no two-column card list). History's page size (12 / 8) and its sort follow the same switch: cards
  have no headers, so they use the default order.
- **One verb.** The Approvals row button, the appointment panel and the visit screen say "Confirm payment"
  (`financesConfirmTitle`); `financesMarkAsPaid` and `financesApprovePayment` are gone. The hints and messages that say
  "marked as paid" are unchanged.
- **The confirm button names the amount**: "Confirm 300 000 UZS" (`financesConfirmAmount`) while the amount can be
  sent; else "Confirm payment". It stays pressable then, as before: a press shows the field errors (the plan said
  "disabled as today"; it never was). In the centred dialog (from 560) the label may take two lines
  (`ShifaDialogSheet(confirmMaxLines = 2)`, FIN-D5c), so the amount is never cut (golden `ConfirmPayment_wideRu`).
- **"View in History" is inside the success banner** after a confirm with a reference. That banner has no 4 s timer: it
  stays until closed, the link is used or the next result replaces it. Plain success banners keep `SUCCESS_BANNER_MS`.
  The kit banner has no action slot, so `HistoryLinkBanner` draws the same surface. Not in the design.
- **History rows show refunds**: "−50 000 UZS" under the amount when `refundedMinor > 0` (cards and table); a refunded
  row's amount is secondary. "Price" reads "Amount" (`clinicPaymentsColAmount`); the channel filter and column read
  "Where paid".
- **Approvals rows have no "Pay in clinic" badge**; a past visit's hint is "Visit ended · not marked as paid" (the row
  shows the date); `financesHintVisitPassed` is gone.
- **Wording.** en "Kept {amount}" → "Left {amount}"; `financesToApproveFoot` says "clinic payments" in en (ru and uz
  already said "at the clinic"); the cap notice's "2 000" has a no-break space in ru and uz too.
- Goldens recorded again: `Approvals_*` (8), `History_*` (10), `ConfirmPayment_sheet`, `_adjusted`, `_receipt`, new
  `ConfirmPayment_wideRu`, `RefundOwed_history`, `RefundOwed_historyWide`, `Calendar_appointmentPanelPayInClinic`,
  `Calendar_appointmentPanelNotCollected`, `Visit_approvePayment`. `ApprovalsBannerTest` pins the banner timer rule.

## Owner decisions of 2026-12-24, detail, Insights, safety, kit (FIN-D5b, the user's calls; the boards show the old look)

- **Payment detail actions.** A payment that owes a refund (`refundDue`) has "Refund payment" as its first, filled
  (destructive) action, "Open appointment" secondary (on the web the filled Refund leads the dialog's button row).
  With nothing owed, "Open appointment" is secondary too and Refund keeps its quiet destructive style.
- **The channel once.** The detail's chip row has no channel tag; the subtitle and the "Paid in app / at the clinic"
  fact line say it.
- **Insights.** To approve is a warning (`KpiTone.Warn`, `ic_clock_18`), not an error. "By service" and "By doctor"
  print full amounts (`moneyText`); the tiles, the chart axes and the donut centre stay compact.
- **No "0 UZS" for money that exists.** `Money.format` prints less than half a sum with its tiyin ("0.30 UZS"), so
  the refund step's button, summary and chip name the exact amount `allLeft` sends, and the ledger's "pay in full"
  the amount it sends; every other amount keeps whole sums.
- **The visit plan's End payment** uses the shared plan lock: the plan is in `unverifiedPlans` (the ledger and the
  plan's detail send nothing for it) from the moment End sends until the outcome is known, so also after a lost answer
  or a call cut off mid-send; a plan locked by another entry's lost answer sends no payment: End reads the plan (a
  fresh read lifts the lock, as elsewhere) and says `paymentOutcomeUnknown`, and the next End sends.
- **Insights after a 403** reads again when the tab is shown again (as Approvals already did), so a role given back
  is seen; the page's own no-access flag is a FIN-D5a file (see below).
- **Kit.** `ShifaPrimaryButton` (and its destructive form) draws the `.sh-press:focus-visible` ring (2 wide, 2
  outside, `Border.Focus`) while it has the keyboard focus; unfocused it is unchanged.
- Not done here: a 403 on the confirm sheet's receipt upload, the no-access state on reopening Finances (both in files
  of package FIN-D5a), and the pull-to-refresh disc after a wheel scroll (Material 3's, no app wrapper; see above).
- Screenshots: `PaymentDetail_*`, `RefundOwed_detail`, `RefundOwed_detailWide` (new), `Insights_*`.
- FIN-D5c (2026-12-24): a 403 on the receipt upload after a confirm reports the payment, then takes the sheet's
  no-access path (`SheetOutcome.Confirmed.receiptForbidden`). The page and History ask again after a 403 when shown
  again (`FinancesViewModel.reopened`; an answered count ends the no-access state). Every list's pull-to-refresh is the
  kit's `ShifaPullToRefreshBox`: the pull is on only while the last pointer over it is not a mouse, so a wheel or
  trackpad scroll past the top no longer leaves the disc on the web (Material releases a pull only on a fling). Goldens
  `Refund_*` and `Insights_*` recorded with the new wording. A 403 drops the rows Approvals and History hold, and a
  403 while a confirm sheet is open locks that visit until a read (the sheet leaves with the tab). An amount longer
  than 15 characters ("100 000 000 UZS") keeps the plain "Confirm payment" label: it could not wrap in the dialog.
- FIN-D5d (2026-12-24, browser run 3): History's cards layout puts the search on its own row and the four dropdowns
  under it in pairs, at every width below the table (the table keeps its one row), so no Russian or Uzbek value is cut;
  a row of four was left out because a roster's doctor name would be cut there. The confirm sheet's method chips wrap
  (`FlowRow`) instead of scrolling off a phone. The kit's focus ring shows only after keyboard input:
  `trackKeyboardInput()` (on the app root, `ShifaSheetHost` and the date picker, each window gets its own events) sets
  it on Tab, an arrow, Enter or Space and clears it on a pointer press (and a sheet's scrim); focus
  itself is untouched. Approvals hints use the one verb ("Visit ended · payment not confirmed", "Payment can be
  confirmed from the visit day"); a finance change made elsewhere (the appointment panel's confirm) removes the page's
  success banner; the no-match state has one "Clear filters". Goldens `History_listMidRu`, `ConfirmPayment_sheetRu`
  (new), `History_listMid` and every `Approvals_*` with a hint or the filter row.

## Tests

`FinancesRepositoryTest`, `FinancesModelsTest`, `FinancesLabelsTest`, `FinancesViewModelTest`,
`ApprovalsViewModelTest`, `ConfirmPaymentViewModelTest`, `HistoryViewModelTest`, `PaymentDetailViewModelTest`,
`RefundViewModelTest`, `InsightsViewModelTest`, `ChartsTest`, `MoneyTest`, `CalendarRepositoryTest`, `DemoBackendTest`,
`ApiTrackingTest`. Screenshots: `Finances_*` (tabs, wide, loading, no access), `Approvals_*` (10), `ConfirmPayment_*`
(6), `NotCollected_sheet`, `History_*` (8), `PaymentDetail_*` (5), `Refund_*` (4), `Insights_*` (6), `Charts_*` (6),
`DataTable_plain`, `DataTable_sortable`, `KpiCard_note`. Shell, panel, booking and visit goldens are named in their
area files.
