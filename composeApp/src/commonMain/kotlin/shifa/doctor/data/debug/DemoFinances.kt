@file:Suppress("ktlint:standard:max-line-length")

package shifa.doctor.data.debug

import io.ktor.http.HttpStatusCode
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import shifa.doctor.data.api.apiJson
import shifa.doctor.data.model.CatalogItem
import shifa.doctor.utils.currentInstant
import kotlin.math.abs
import kotlin.math.floor

/**
 * The demo clinic's Finances (DOC-2), in memory, answered in the backend's shapes (exec/doctor-app.md section 4):
 * Approvals (six visits, one of them the colleague calendar's 202), confirm and not collected, History (PAY-101 to
 * PAY-114 and every confirm of the session), detail, refunds, receipts and Insights computed from the same payments.
 * One currency, UZS: this class plays the server, so it may add amounts up; the app never does.
 */
internal class DemoFinances(
    private val today: () -> LocalDate,
    private val services: String, // DEMO_SERVICES
    private val catalogue: () -> List<CatalogItem>, // DemoClinic's items
    private val seededReceipt: () -> ByteArray, // demoPdf() (private to DemoBackend)
) {
    class Answer(
        val status: HttpStatusCode,
        val json: JsonElement? = null,
        val file: Pair<ByteArray, String>? = null,
        val settled: JsonObject? = null, // a row for the old payments list, after a confirm (D2)
    )

    private class Visit(
        val id: Long,
        val day: LocalDate,
        val minutes: Int,
        val patientId: Long,
        val doctorId: Long,
        val serviceId: Long?,
        val serviceTitle: String?,
        val priceMinor: Long,
        val hint: String? = null,
        val status: String = "CONFIRMED",
        val duration: Int = 30,
    ) {
        val start: Instant get() = at(day, minutes)
    }

    private class Refund(
        val id: Long,
        val amountMinor: Long,
        val reasonCode: String?,
        val at: Instant,
    )

    private class Payment(
        val number: Long,
        val channel: String,
        val amountMinor: Long,
        val paidAt: Instant,
        val provider: String?, // APP lines
        val method: String?, // CLINIC lines
        val patientId: Long,
        val appointmentId: Long,
        val visitStart: Instant,
        val serviceTitle: String?,
        val doctorId: Long,
        val note: String? = null,
        val reference: String? = null,
        val refunds: MutableList<Refund> = mutableListOf(),
        var receipt: Triple<ByteArray, String, Instant>? = null,
        var refundRequired: Boolean = false, // the visit's flag (a paid visit cancelled)
    ) {
        val ref: String get() = "PAY-$number"
        val refundedMinor: Long get() = refunds.sumOf { it.amountMinor }
        val collectedMinor: Long get() = amountMinor - refundedMinor
        val refundDue: Boolean get() = refundRequired && collectedMinor > 0
        val status: String get() =
            when {
                refundedMinor == 0L -> "PAID"
                collectedMinor == 0L -> "REFUNDED"
                else -> "PARTIALLY_REFUNDED"
            }
    }

    private val visits: MutableList<Visit> = seedVisits()
    private val payments: MutableList<Payment> = seedPayments()
    private val confirmed = mutableMapOf<Long, String>() // appointment → its desk payment's reference
    private val notCollected = mutableSetOf<Long>()
    private var lastNumber = 114L
    private var lastRefund = 302L // the seeded refunds are 301 and 302
    private var lastBooked = 9100L

    /** Everything confirmed in this session (UZS): the old dashboard's revenue adds it (D2, one money list). */
    var settledMinor = 0L
        private set

    /** The answer to a Finances request, or null when [path] isn't one. */
    fun handle(
        method: String,
        path: String,
        params: Map<String, String>,
        body: String,
        file: Pair<ByteArray, String>?,
    ): Answer? {
        val sub = path.removePrefix("clinics/1/finance/").takeIf { it != path } ?: return null
        val visitAction = Regex("appointments/(\\d+)/(confirm-payment|not-collected)").matchEntire(sub)
        val history = Regex("payment-history/([^/]+)(/receipt|/refunds)?").matchEntire(sub)
        return when {
            method == "GET" && sub == "approvals" -> ok(approvals(params))
            method == "GET" && sub == "approvals/count" -> ok(count())
            method == "POST" && visitAction != null -> {
                val id = visitAction.groupValues[1].toLong()
                val sent = runCatching { apiJson.parseToJsonElement(body).jsonObject }.getOrNull()
                if (visitAction.groupValues[2] == "confirm-payment") confirm(id, sent) else markNotCollected(id, sent)
            }
            method == "GET" && sub == "payment-history" -> ok(historyPage(params))
            method == "GET" && sub == "insights" -> ok(insights(params))
            history != null -> {
                val p = find(history.groupValues[1]) ?: return fail(HttpStatusCode.NotFound, "NOT_FOUND")
                when {
                    history.groupValues[2] == "" && method == "GET" -> ok(detail(p))
                    history.groupValues[2] == "/refunds" && method == "POST" -> refund(p, body)
                    history.groupValues[2] == "/receipt" && method == "POST" -> attach(p, file)
                    history.groupValues[2] == "/receipt" && method == "GET" ->
                        p.receipt?.let { (bytes, type, _) -> Answer(HttpStatusCode.OK, file = bytes to type) }
                            ?: fail(HttpStatusCode.NotFound, "NOT_FOUND")
                    else -> null
                }
            }
            else -> null
        }
    }

    // ----- approvals -----

    private fun open(): List<Visit> =
        visits.filter { it.id !in confirmed && it.id !in notCollected && it.priceMinor > 0 }.sortedWith(
            compareBy({ it.start }, { it.id }),
        )

    private fun bucket(v: Visit): String =
        when (today().daysUntil(v.day)) {
            in Int.MIN_VALUE..-1 -> "OVERDUE"
            0 -> "TODAY"
            1 -> "TOMORROW"
            else -> "LATER"
        }

    private fun approvals(params: Map<String, String>): JsonObject {
        val all = open()
        val q = params["q"]?.trim().orEmpty().lowercase()
        val f1 =
            all.filter { v ->
                (
                    q.isEmpty() || PATIENTS[v.patientId].orEmpty().lowercase().contains(q) ||
                        v.serviceTitle.orEmpty().lowercase().contains(q) || q == v.patientId.toString()
                ) &&
                    (params["doctorId"]?.toLongOrNull()?.let { it == v.doctorId } ?: true) &&
                    (params["service"]?.let { it == v.serviceTitle } ?: true)
            }
        val f2 =
            when (params["filter"] ?: "ALL") {
                "TODAY" -> f1.filter { bucket(it) == "TODAY" }
                "UPCOMING" -> f1.filter { bucket(it) == "TOMORROW" || bucket(it) == "LATER" }
                "OVERDUE" -> f1.filter { bucket(it) == "OVERDUE" }
                else -> f1
            }
        val page = params["page"]?.toIntOrNull() ?: 0
        val size = params["size"]?.toIntOrNull() ?: 50
        val groups = f2.groupBy { if (bucket(it) == "OVERDUE") null else it.day }
        val desk =
            payments.filter {
                it.channel == "CLINIC" && local(it.paidAt).date == today()
            }.sortedByDescending { it.paidAt }
        return buildJsonObject {
            put("content", JsonArray(f2.drop(page * size).take(size).map(::approvalRow)))
            put("totalElements", f2.size)
            put("last", (page + 1) * size >= f2.size)
            put("page", page)
            put("size", size)
            put(
                "counts",
                buildJsonObject {
                    put("all", f1.size)
                    put("today", f1.count { bucket(it) == "TODAY" })
                    put("upcoming", f1.count { bucket(it) == "TOMORROW" || bucket(it) == "LATER" })
                    put("overdue", f1.count { bucket(it) == "OVERDUE" })
                },
            )
            put("count", f2.size)
            put("totals", totals(f2.map { it.priceMinor }))
            put(
                "groups",
                JsonArray(
                    groups.map { (day, rows) ->
                        buildJsonObject {
                            put("bucket", bucket(rows.first()))
                            put("clinicDay", day?.toString())
                            put("count", rows.size)
                            put("totals", totals(rows.map { it.priceMinor }))
                        }
                    },
                ),
            )
            put(
                "doctors",
                JsonArray(
                    all.groupBy { it.doctorId }.map { (id, rows) ->
                        buildJsonObject {
                            put("id", id)
                            put("name", DOCTORS[id])
                            put("count", rows.size)
                        }
                    },
                ),
            )
            put("services", JsonArray(all.mapNotNull { it.serviceTitle }.distinct().sorted().map(::JsonPrimitive)))
            put("confirmedToday", JsonArray(desk.map(::confirmedRow)))
            put("confirmedTodayCount", desk.size)
            put("confirmedTodayTotals", totals(desk.map { it.amountMinor }))
            put("today", today().toString())
            put("timeZone", ZONE_ID)
            put("truncated", false)
        }
    }

    private fun approvalRow(v: Visit) =
        buildJsonObject {
            put("appointmentId", v.id)
            put("startAt", v.start.toString())
            put("endAt", v.start.plus(v.duration, DateTimeUnit.MINUTE).toString())
            put("clinicDay", v.day.toString())
            put("bucket", bucket(v))
            put("canConfirm", v.day <= today())
            put("hint", v.hint)
            put("appointmentStatus", v.status)
            put("patientId", v.patientId)
            put("patientName", PATIENTS[v.patientId])
            put("doctorId", v.doctorId)
            put("doctorName", DOCTORS[v.doctorId])
            put("serviceId", v.serviceId)
            put("serviceTitle", v.serviceTitle)
            put("priceMinor", v.priceMinor)
            put("currency", UZS)
        }

    private fun confirmedRow(p: Payment) =
        buildJsonObject {
            put("paymentRef", p.ref)
            put("paymentNumber", p.number)
            put("appointmentId", p.appointmentId)
            put("patientId", p.patientId)
            put("patientName", PATIENTS[p.patientId])
            put("doctorName", DOCTORS[p.doctorId])
            put("serviceTitle", p.serviceTitle)
            put("amountMinor", p.amountMinor)
            put("currency", UZS)
            put("method", p.method)
            put("paidAt", p.paidAt.toString())
            put("confirmedByName", DOCTORS[DEMO_DOCTOR])
            put("hasReceipt", p.receipt != null)
        }

    private fun count(): JsonObject {
        val due = open().filter { it.day <= today() }
        return buildJsonObject {
            put("count", due.size)
            put("totals", totals(due.map { it.priceMinor }))
            put("truncated", false)
        }
    }

    // ----- confirm and not collected -----

    private fun confirm(
        id: Long,
        sent: JsonObject?,
    ): Answer {
        val v = visits.firstOrNull { it.id == id } ?: return fail(HttpStatusCode.NotFound, "NOT_FOUND")
        confirmed[id]?.let { ref ->
            return Answer(
                HttpStatusCode.Conflict,
                apiJson.parseToJsonElement(
                    """{"status":409,"code":"PAYMENT_ALREADY_CONFIRMED","paymentChannel":"CLINIC","paymentRef":"$ref"}""",
                ),
            )
        }
        if (v.day > today()) return Answer(HttpStatusCode.Conflict, code(409, "PAYMENT_TOO_EARLY"))
        val amount = sent?.long("amountMinor") ?: 0
        val method = sent?.str("method")
        if (amount < 1 || method !in DESK_METHODS) return Answer(HttpStatusCode.BadRequest, code(400, "VALIDATION"))
        if (sent?.str("currency")?.let { it != UZS } == true) {
            return Answer(HttpStatusCode.BadRequest, code(400, "PAYMENT_CURRENCY_MISMATCH"))
        }
        val note = sent?.str("note")?.takeIf { it.isNotBlank() }
        if (amount != v.priceMinor && note == null) {
            return Answer(
                HttpStatusCode.BadRequest,
                code(400, "PAYMENT_NOTE_REQUIRED"),
            )
        }
        val now = currentInstant()
        val p =
            Payment(
                ++lastNumber, "CLINIC", amount, now, null, method, v.patientId, v.id, v.start, v.serviceTitle, v.doctorId,
                note = note, reference = sent?.str("reference"),
            )
        payments.add(0, p)
        confirmed[id] = p.ref
        notCollected -= id
        settledMinor += amount
        val answer =
            buildJsonObject {
                put("paymentRef", p.ref)
                put("paymentNumber", p.number)
                put("paidAt", now.toString())
                put("appointmentId", id)
                put("clinicId", 1)
                put("amountMinor", amount)
                put("currency", UZS)
                put("expectedAmountMinor", v.priceMinor)
                put("method", method)
                put("serviceTitle", v.serviceTitle)
                put("confirmedByName", DOCTORS[DEMO_DOCTOR])
                put("paymentChannel", "CLINIC")
                put("appointmentPaymentStatus", "PAID")
            }
        val settled =
            buildJsonObject {
                put("id", 950 + p.number)
                put("amountMinor", amount)
                put("currency", UZS)
                put("method", method)
                put("linkedAppointmentId", id)
                put("recordedAt", now.toString())
                put("patientId", v.patientId)
                put("patientName", PATIENTS[v.patientId])
                put("doctorProfileId", v.doctorId)
                put("doctorName", DOCTORS[v.doctorId])
                put("paymentNumber", p.number)
                put("paymentRef", p.ref)
                put("kind", "APPOINTMENT_SETTLEMENT")
                note?.let { put("memo", it) }
            }
        return Answer(HttpStatusCode.OK, answer, settled = settled)
    }

    private fun markNotCollected(
        id: Long,
        sent: JsonObject?,
    ): Answer {
        val v = visits.firstOrNull { it.id == id } ?: return fail(HttpStatusCode.NotFound, "NOT_FOUND")
        confirmed[id]?.let {
            return Answer(
                HttpStatusCode.Conflict,
                apiJson.parseToJsonElement(
                    """{"status":409,"code":"PAYMENT_ALREADY_CONFIRMED","paymentChannel":"CLINIC","paymentRef":"$it"}""",
                ),
            )
        }
        if (v.day > today()) return Answer(HttpStatusCode.Conflict, code(409, "PAYMENT_TOO_EARLY"))
        val reason =
            sent?.str("reason")?.takeIf {
                it.isNotBlank()
            } ?: return Answer(HttpStatusCode.BadRequest, code(400, "VALIDATION"))
        notCollected += id
        return ok(
            buildJsonObject {
                put("appointmentId", id)
                put("reason", reason)
                put("markedAt", currentInstant().toString())
            },
        )
    }

    /** The payment fields of the demo's calendar row [appointmentId] (the colleague's 202 today). */
    fun calendarFields(appointmentId: Long): Map<String, JsonElement> {
        val ref = confirmed[appointmentId]
        return if (ref != null) {
            // The visit becomes REFUNDED only when its payment holds no money any more.
            val refunded = payments.first { it.ref == ref }.collectedMinor == 0L
            mapOf(
                "paymentStatus" to JsonPrimitive(if (refunded) "REFUNDED" else "PAID"),
                "paymentChannel" to JsonPrimitive("CLINIC"),
                "paymentRef" to JsonPrimitive(ref),
                "canConfirmPayment" to JsonPrimitive(false),
                "paymentNotCollected" to JsonPrimitive(false),
            )
        } else {
            mapOf(
                "canConfirmPayment" to JsonPrimitive(visits.any { it.id == appointmentId && it.day <= today() }),
                "paymentNotCollected" to JsonPrimitive(appointmentId in notCollected),
            )
        }
    }

    /**
     * A booking (`POST schedule/book`, DOC-11) with a priced service or catalogue item, not by video, joins Approvals.
     * Returns the answer's service fields when the body named a service the demo knows, else `{}`. The demo prices
     * in UZS only (its one currency): a doctor service's UZS row for the location, else its general UZS row.
     */
    fun booked(body: String): JsonObject {
        val o = runCatching { apiJson.parseToJsonElement(body).jsonObject }.getOrNull() ?: return JsonObject(emptyMap())
        val serviceId = o.long("serviceId")
        val itemId = o.long("catalogItemId")
        val location = o.long("locationId")
        val (title, price) =
            when {
                serviceId != null -> {
                    val s =
                        apiJson.parseToJsonElement(services).jsonArray.map { it.jsonObject }
                            .firstOrNull { it.long("id") == serviceId } ?: return JsonObject(emptyMap())
                    val uzs =
                        s["prices"]?.jsonArray?.map { it.jsonObject }.orEmpty().filter {
                            it.str(
                                "currency",
                            ) == UZS
                        }
                    val row =
                        uzs.firstOrNull {
                            it.long(
                                "locationId",
                            ) == location
                        } ?: uzs.firstOrNull { it.long("locationId") == null }
                    s.str("title") to (row?.long("amountMinor") ?: 0)
                }
                itemId != null -> {
                    val item = catalogue().firstOrNull { it.id == itemId } ?: return JsonObject(emptyMap())
                    // One currency: an item priced in another (the editable demo catalogue) books without a payment.
                    item.title to (if (item.currency == UZS) item.defaultPriceMinor else 0)
                }
                else -> return JsonObject(emptyMap())
            }
        val start = o.str("startAt")?.let { runCatching { Instant.parse(it) }.getOrNull() }
        if (price > 0 && o["isVideo"]?.jsonPrimitive?.booleanOrNull != true && start != null) {
            val local = local(start)
            visits +=
                Visit(
                    ++lastBooked,
                    local.date,
                    local.hour * 60 + local.minute,
                    o.long("patientId") ?: 0,
                    o.long("resourceDoctorId") ?: DEMO_DOCTOR,
                    serviceId,
                    title,
                    price,
                    duration = o.long("slotMinutes")?.toInt() ?: 30,
                )
        }
        return buildJsonObject {
            put("serviceTitle", title)
            serviceId?.let { put("serviceId", it) }
        }
    }

    // ----- history, detail, refunds, receipts -----

    private fun find(ref: String): Payment? {
        val n = ref.removePrefix("#").uppercase().removePrefix("PAY-").toLongOrNull()
        return payments.firstOrNull { it.number == n }
    }

    /** The period's bounds by the backend's rule: `to` is the start of tomorrow; null for `all`. */
    private fun bounds(period: String?): Pair<LocalDate, LocalDate>? {
        val t = today()
        val first = LocalDate(t.year, t.month, 1)
        val from =
            when (period) {
                "30d" -> t.minus(DatePeriod(days = 29))
                "mtd" -> first
                "3m" -> first.minus(DatePeriod(months = 2))
                "6m" -> first.minus(DatePeriod(months = 5))
                else -> return null
            }
        return from to t.plus(DatePeriod(days = 1))
    }

    private fun filtered(params: Map<String, String>): List<Payment> {
        val range = bounds(params["period"])
        val q = params["q"]?.trim().orEmpty().lowercase().removePrefix("#").removePrefix("pay-")
        return payments.filter { p ->
            (range == null || local(p.paidAt).date.let { it >= range.first && it < range.second }) &&
                (params["channel"]?.let { it == p.channel } ?: true) &&
                (params["status"]?.let { it == p.status } ?: true) &&
                (params["doctorId"]?.toLongOrNull()?.let { it == p.doctorId } ?: true) &&
                (
                    q.isEmpty() || p.number.toString() == q ||
                        PATIENTS[p.patientId].orEmpty().lowercase().contains(
                            q,
                        ) ||
                        p.serviceTitle.orEmpty().lowercase().contains(q)
                )
        }
    }

    private fun historyPage(params: Map<String, String>): JsonObject {
        val rows = filtered(params)
        val sorted =
            when (params["sort"]) {
                "ref" -> rows.sortedBy { it.number }
                "patient" -> rows.sortedBy { PATIENTS[it.patientId] }
                "appointment" -> rows.sortedBy { it.visitStart }
                "service" -> rows.sortedBy { it.serviceTitle }
                "amount" -> rows.sortedBy { it.amountMinor }
                "channel" -> rows.sortedBy { it.channel }
                "status" -> rows.sortedBy { it.status }
                else -> rows.sortedBy { it.paidAt }
            }.let { if (params["dir"] == "asc") it else it.reversed() }
        val page = params["page"]?.toIntOrNull() ?: 0
        val size = params["size"]?.toIntOrNull() ?: 12
        val range = bounds(params["period"])
        return buildJsonObject {
            put("content", JsonArray(sorted.drop(page * size).take(size).map { row(it) }))
            put("number", page)
            put("size", size)
            put("totalElements", rows.size)
            put("totalPages", (rows.size + size - 1) / size)
            put(
                "totals",
                JsonArray(
                    if (rows.isEmpty()) {
                        emptyList()
                    } else {
                        listOf(
                            buildJsonObject {
                                put("currency", UZS)
                                put("paymentCount", rows.size)
                                put("grossMinor", rows.sumOf { it.amountMinor })
                                put("refundedMinor", rows.sumOf { it.refundedMinor })
                                put("collectedMinor", rows.sumOf { it.collectedMinor })
                            },
                        )
                    },
                ),
            )
            put("timeZone", ZONE_ID)
            put("from", range?.first?.atStartOfDayIn(ZONE)?.toString())
            put("to", range?.second?.atStartOfDayIn(ZONE)?.toString())
        }
    }

    private fun row(
        p: Payment,
        more: JsonObjectBuilder.() -> Unit = {},
    ) = buildJsonObject {
        put("ref", p.ref)
        put("number", p.number)
        put("channel", p.channel)
        put("status", p.status)
        put("amountMinor", p.amountMinor)
        put("refundedMinor", p.refundedMinor)
        put("collectedMinor", p.collectedMinor)
        put("currency", UZS)
        put("paidAt", p.paidAt.toString())
        put("providerCode", p.provider?.uppercase())
        put("providerName", p.provider)
        put("clinicMethod", p.method)
        put("patientId", p.patientId)
        put("patientName", PATIENTS[p.patientId])
        put("appointmentId", p.appointmentId)
        put("appointmentStartAt", p.visitStart.toString())
        put("serviceTitle", p.serviceTitle)
        put("doctorId", p.doctorId)
        put("doctorName", DOCTORS[p.doctorId])
        put("hasReceipt", p.receipt != null)
        put("refundDue", p.refundDue)
        more()
    }

    private fun detail(p: Payment) =
        row(p) {
            val clinic = p.channel == "CLINIC"
            put("reference", p.reference)
            put("note", p.note)
            put("confirmedByName", if (clinic) DOCTORS[DEMO_DOCTOR] else null)
            put("confirmedByUserId", if (clinic) 1 else null)
            put("refundableMinor", p.collectedMinor)
            put("refundRoutes", JsonArray(if (p.collectedMinor > 0) listOf(JsonPrimitive("CLINIC")) else emptyList()))
            put(
                "refunds",
                JsonArray(
                    p.refunds.map { r ->
                        buildJsonObject {
                            put("id", r.id)
                            put("amountMinor", r.amountMinor)
                            put("currency", UZS)
                            put("route", "CLINIC")
                            put("status", "REFUNDED")
                            put("reasonCode", r.reasonCode)
                            put("createdAt", r.at.toString())
                            put("byName", DOCTORS[DEMO_DOCTOR])
                        }
                    },
                ),
            )
            put(
                "receipt",
                p.receipt?.let { (bytes, type, at) ->
                    buildJsonObject {
                        put(
                            "fileName",
                            "receipt-${p.ref}.${if (type == "application/pdf") "pdf" else type.substringAfter('/')}",
                        )
                        put("contentType", type)
                        put("sizeBytes", bytes.size)
                        put("uploadedAt", at.toString())
                    }
                } ?: JsonNull,
            )
            put("canAttachReceipt", clinic)

            fun event(
                type: String,
                at: Instant,
                amount: Long,
            ) = buildJsonObject {
                put("type", type)
                put("at", at.toString())
                put("amountMinor", amount)
                put("currency", UZS)
            }
            put(
                "events",
                JsonArray(
                    listOf(event("PAID", p.paidAt, p.amountMinor)) +
                        (if (clinic) listOf(event("CONFIRMED", p.paidAt, p.amountMinor)) else emptyList()) +
                        p.refunds.map { event("REFUNDED", it.at, it.amountMinor) },
                ),
            )
        }

    private fun refund(
        p: Payment,
        body: String,
    ): Answer {
        val o = runCatching { apiJson.parseToJsonElement(body).jsonObject }.getOrNull()
        val amount = o?.long("amountMinor") ?: 0
        if (amount <= 0) return Answer(HttpStatusCode.BadRequest, code(400, "VALIDATION"))
        if (o?.str("route") == "CARD") return conflict("REFUND_ROUTE_NOT_AVAILABLE", p)
        if (amount > p.collectedMinor) return conflict("REFUND_EXCEEDS_REMAINING", p)
        p.refunds += Refund(++lastRefund, amount, o?.str("reasonCode"), currentInstant())
        return Answer(
            HttpStatusCode.Created,
            buildJsonObject {
                put("refundId", lastRefund)
                put("paymentRef", p.ref)
                put("refundableMinor", p.collectedMinor)
            },
        )
    }

    private fun conflict(
        reason: String,
        p: Payment,
    ) = Answer(
        HttpStatusCode.Conflict,
        apiJson.parseToJsonElement(
            """{"status":409,"code":"CONFLICT","reason":"$reason","refundableMinor":${p.collectedMinor}}""",
        ),
    )

    private fun attach(
        p: Payment,
        file: Pair<ByteArray, String>?,
    ): Answer {
        // An online payment takes no receipt (the backend's 404).
        if (p.channel != "CLINIC") return fail(HttpStatusCode.NotFound, "NOT_FOUND")
        if (file == null || file.first.isEmpty()) {
            return Answer(
                HttpStatusCode.BadRequest,
                code(400, "RECEIPT_FILE_INVALID"),
            )
        }
        val now = currentInstant()
        p.receipt = Triple(file.first, file.second, now)
        return ok(
            buildJsonObject {
                put("paymentRef", p.ref)
                put(
                    "receipt",
                    buildJsonObject {
                        put("fileName", "receipt-${p.ref}")
                        put("contentType", file.second)
                        put("sizeBytes", file.first.size)
                    },
                )
                put("uploadedAt", now.toString())
                put("uploadedByName", DOCTORS[DEMO_DOCTOR])
            },
        )
    }

    // ----- insights -----

    private fun insights(params: Map<String, String>): JsonObject {
        val code = params["period"]?.takeIf { it in setOf("30d", "mtd", "3m", "6m") } ?: "30d"
        val (from, to) = bounds(code)!!
        val span = from.daysUntil(to)
        val before = from.minus(DatePeriod(days = span)) to from
        val channel = params["channel"]
        val doctor = params["doctorId"]?.toLongOrNull()

        fun inRange(
            p: Payment,
            r: Pair<LocalDate, LocalDate>,
        ) = local(p.paidAt).date.let { it >= r.first && it < r.second }
        val base = payments.filter { (channel == null || it.channel == channel) && (doctor == null || it.doctorId == doctor) }
        val rows = base.filter { inRange(it, from to to) }
        val collected = rows.sumOf { it.collectedMinor }
        val previous = base.filter { inRange(it, before) }.sumOf { it.collectedMinor }

        fun sums(
            list: List<Payment>,
            more: JsonObjectBuilder.() -> Unit,
        ) = buildJsonObject {
            put("paymentCount", list.size)
            put("grossMinor", list.sumOf { it.amountMinor })
            put("refundedMinor", list.sumOf { it.refundedMinor })
            put("refundCount", list.sumOf { it.refunds.size })
            put("collectedMinor", list.sumOf { it.collectedMinor })
            more()
        }

        // Percentages round half away from zero (HALF_UP), as the backend's. A ratio, not an amount: in Double so no
        // product of two large amounts can overflow and wrap into the ±999 range.
        fun percent(
            part: Long,
            whole: Long,
        ): Long? {
            if (whole == 0L) return null
            val rounded = floor(abs(part.toDouble()) * 100 / whole + 0.5).toLong()
            return if (part < 0) -rounded else rounded
        }

        fun share(part: Long) = percent(part, collected)
        val app = rows.filter { it.channel == "APP" }
        val clinic = rows.filter { it.channel == "CLINIC" }
        val monthly = code == "6m"
        val edges =
            generateSequence(from) { if (monthly) it.plus(DatePeriod(months = 1)) else it.plus(DatePeriod(days = 7)) }
                .takeWhile { it < to }.toList()
        // Paid visits that still hold money; the busiest cell is the largest, the earliest weekday and hour on a tie.
        val heat =
            rows.filter { it.collectedMinor > 0 }.groupBy {
                local(it.visitStart).let {
                        t ->
                    t.dayOfWeek.isoDayNumber to t.hour
                }
            }
        val busiest =
            heat.entries.minWithOrNull(compareBy({ -it.value.size }, { it.key.first }, { it.key.second }))?.key
        val due = open().filter { it.day <= today() }
        val dueTotals = due.filter { doctor == null || it.doctorId == doctor }.map { it.priceMinor }
        return buildJsonObject {
            put(
                "period",
                buildJsonObject {
                    put("code", code)
                    put("from", from.atStartOfDayIn(ZONE).toString())
                    put("to", to.atStartOfDayIn(ZONE).toString())
                    put("previousFrom", before.first.atStartOfDayIn(ZONE).toString())
                    put("previousTo", before.second.atStartOfDayIn(ZONE).toString())
                    put("timeZone", ZONE_ID)
                    put("bucket", if (monthly) "MONTH" else "WEEK")
                },
            )
            put("currency", UZS)
            put("otherCurrencies", JsonArray(emptyList()))
            put(
                "collected",
                sums(rows) {
                    put("previousCollectedMinor", previous)
                    // As the backend: no change figure beyond ±999 % (no meaningful comparison).
                    put("deltaPercent", percent(collected - previous, previous)?.takeIf { it in -999L..999L })
                },
            )
            put("app", sums(app) { put("sharePercent", share(app.sumOf { it.collectedMinor })) })
            put("clinic", sums(clinic) { put("sharePercent", share(clinic.sumOf { it.collectedMinor })) })
            put(
                "toApprove",
                buildJsonObject {
                    put("count", due.size)
                    put("totals", totals(dueTotals))
                },
            )
            put(
                "trend",
                JsonArray(
                    edges.map { start ->
                        val end =
                            minOf(
                                if (monthly) start.plus(DatePeriod(months = 1)) else start.plus(DatePeriod(days = 7)),
                                to,
                            )
                        val inBucket = rows.filter { inRange(it, start to end) }
                        buildJsonObject {
                            put("from", start.toString())
                            put("to", end.toString())
                            put("paymentCount", inBucket.size)
                            put(
                                "appCollectedMinor",
                                inBucket.filter { it.channel == "APP" }.sumOf { it.collectedMinor },
                            )
                            put(
                                "clinicCollectedMinor",
                                inBucket.filter { it.channel == "CLINIC" }.sumOf { it.collectedMinor },
                            )
                            put("collectedMinor", inBucket.sumOf { it.collectedMinor })
                            put("refundedMinor", inBucket.sumOf { it.refundedMinor })
                        }
                    },
                ),
            )
            put(
                "byService",
                buildJsonObject {
                    put(
                        "items",
                        JsonArray(
                            rows.groupBy { it.serviceTitle }.map { (title, list) ->
                                buildJsonObject {
                                    put("serviceTitle", title)
                                    put("paymentCount", list.size)
                                    put(
                                        "appCollectedMinor",
                                        list.filter { it.channel == "APP" }.sumOf { it.collectedMinor },
                                    )
                                    put(
                                        "clinicCollectedMinor",
                                        list.filter { it.channel == "CLINIC" }.sumOf { it.collectedMinor },
                                    )
                                    put("collectedMinor", list.sumOf { it.collectedMinor })
                                }
                            }.sortedByDescending { it["collectedMinor"]!!.jsonPrimitive.longOrNull },
                        ),
                    )
                    put("otherPaymentCount", 0)
                    put("otherCollectedMinor", 0)
                },
            )
            put(
                "byDoctor",
                buildJsonObject {
                    put(
                        "items",
                        JsonArray(
                            rows.groupBy { it.doctorId }.map { (id, list) ->
                                buildJsonObject {
                                    put("doctorId", id)
                                    put("doctorName", DOCTORS[id])
                                    put("paymentCount", list.size)
                                    put("collectedMinor", list.sumOf { it.collectedMinor })
                                    put("sharePercent", share(list.sumOf { it.collectedMinor }))
                                }
                            },
                        ),
                    )
                    put("otherPaymentCount", 0)
                    put("otherCollectedMinor", 0)
                },
            )
            put(
                "heatmap",
                JsonArray(
                    heat.map { (cell, list) ->
                        buildJsonObject {
                            put("weekday", cell.first)
                            put("hour", cell.second)
                            put("paidVisits", list.size)
                        }
                    },
                ),
            )
            put("busiestWeekday", busiest?.first)
            put("busiestHour", busiest?.second)
        }
    }

    // ----- fixtures -----

    private fun seedVisits(): MutableList<Visit> {
        val t = today()
        return mutableListOf(
            Visit(9001, t.minus(DatePeriod(days = 3)), 10 * 60, 14, 21, 2, "Consultation", 15_000_000, "VISIT_PASSED"),
            Visit(9002, t.minus(DatePeriod(days = 1)), 14 * 60, 15, 22, 3, "Cleaning", 30_000_000, "VISIT_PASSED"),
            Visit(9003, t, 9 * 60, 16, 21, null, "Root canal treatment", 20_000_000, "VISIT_ENDED", "COMPLETED"),
            // The colleague calendar's 10:30 visit today (demoColleagueCalendar), so the panel works in demo mode.
            Visit(202, t, 10 * 60 + 30, 11, 22, 3, "Cleaning", 30_000_000),
            Visit(9004, t.plus(DatePeriod(days = 1)), 11 * 60, 12, 21, 4, "Follow-up visit", 10_000_000),
            Visit(9005, t.plus(DatePeriod(days = 3)), 16 * 60, 13, 22, 2, "Consultation", 15_000_000),
        )
    }

    private fun seedPayments(): MutableList<Payment> {
        val t = today()
        // days ago, hour, provider (APP) or desk method (CLINIC), amount, patient, doctor, service
        val seed =
            listOf(
                Seed(2, 10, "Click", null, 15_000_000, 11, 21, "Consultation"),
                Seed(5, 11, null, "CASH", 30_000_000, 12, 22, "Cleaning"),
                Seed(9, 9, "Stripe", null, 15_000_000, 13, 21, "Consultation"),
                Seed(13, 15, null, "CARD_EXTERNAL", 25_000_000, 14, 21, "Root canal treatment"),
                Seed(18, 10, "Click", null, 10_000_000, 15, 22, "Follow-up visit"),
                Seed(24, 16, null, "TRANSFER", 30_000_000, 16, 22, "Cleaning"),
                Seed(31, 9, "Click", null, 15_000_000, 11, 21, "Consultation"),
                Seed(38, 11, "Stripe", null, 20_000_000, 12, 21, "Root canal treatment"),
                Seed(45, 14, null, "CASH", 10_000_000, 13, 22, "Follow-up visit"),
                Seed(52, 10, "Click", null, 30_000_000, 14, 22, "Cleaning"),
                Seed(59, 15, null, "CARD_EXTERNAL", 15_000_000, 15, 21, "Consultation"),
                Seed(66, 9, "Stripe", null, 15_000_000, 16, 21, "Consultation"),
                Seed(73, 12, null, "TRANSFER", 20_000_000, 11, 22, "Root canal treatment"),
                Seed(80, 10, "Click", null, 10_000_000, 12, 21, "Follow-up visit"),
            )
        return seed.mapIndexed { i, s ->
            val start = at(t.minus(DatePeriod(days = s.daysAgo)), s.hour * 60)
            Payment(
                101L + i, if (s.provider != null) "APP" else "CLINIC", s.amount, start, s.provider, s.method, s.patient,
                9201L + i, start, s.service, s.doctor,
            )
        }.sortedByDescending { it.paidAt }.toMutableList().also { list ->
            fun pay(n: Long) = list.first { it.number == n }
            // PAY-102 partly refunded with its visit cancelled (a refund is owed), PAY-107 refunded in full, two clinic
            // payments with a receipt.
            pay(102).refunds += Refund(301, 5_000_000, "OVERCHARGE", pay(102).paidAt.plus(1, DateTimeUnit.DAY, ZONE))
            pay(102).refundRequired = true
            pay(
                107,
            ).refunds += Refund(302, 15_000_000, "VISIT_CANCELLED", pay(107).paidAt.plus(2, DateTimeUnit.DAY, ZONE))
            listOf(104L, 106L).forEach {
                    n ->
                pay(n).receipt = Triple(seededReceipt(), "application/pdf", pay(n).paidAt)
            }
        }
    }

    private class Seed(
        val daysAgo: Int,
        val hour: Int,
        val provider: String?,
        val method: String?,
        val amount: Long,
        val patient: Long,
        val doctor: Long,
        val service: String,
    )

    private fun ok(json: JsonElement) = Answer(HttpStatusCode.OK, json)

    private fun fail(
        status: HttpStatusCode,
        code: String,
    ) = Answer(status, code(status.value, code))

    private fun code(
        status: Int,
        code: String,
    ) = apiJson.parseToJsonElement("""{"error":$status,"status":$status,"code":"$code","requestId":"demo"}""")

    private fun totals(amounts: List<Long>) =
        JsonArray(
            if (amounts.isEmpty()) {
                emptyList()
            } else {
                listOf(
                    buildJsonObject {
                        put("currency", UZS)
                        put("count", amounts.size)
                        put("amountMinor", amounts.sum())
                    },
                )
            },
        )

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.longOrNull

    private companion object {
        const val UZS = "UZS"
        const val ZONE_ID = "Asia/Tashkent"
        val ZONE = TimeZone.of(ZONE_ID)
        const val DEMO_DOCTOR = 21L
        val DESK_METHODS = setOf("CASH", "CARD_EXTERNAL", "TRANSFER")
        val DOCTORS = mapOf(21L to "Aziza Karimova", 22L to "Bobur Aliyev")
        val PATIENTS =
            mapOf(
                11L to "Dilnoza Rahimova",
                12L to "Jasur Karimov",
                13L to "Malika Tursunova",
                14L to "Nodira Saidova",
                15L to "Sardor Umarov",
                16L to "Kamola Ismoilova",
            )

        fun at(
            day: LocalDate,
            minutes: Int,
        ): Instant = LocalDateTime(day, LocalTime(minutes / 60, minutes % 60)).toInstant(ZONE)

        fun local(instant: Instant) = instant.toLocalDateTime(ZONE)
    }
}
