package shifa.doctor.ui.finances

import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.isSuccess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import shifa.doctor.data.api.createHttpClient
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.tracking.RecordingTracker
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.financesReceiptAdded
import shifa.doctor.generated.resources.financesReceiptDownloadFailed
import shifa.doctor.generated.resources.financesReceiptSaved
import shifa.doctor.generated.resources.financesReceiptTooLarge
import shifa.doctor.generated.resources.financesReceiptWrongType
import shifa.doctor.generated.resources.financesRefunded
import shifa.doctor.stopAll
import shifa.doctor.utils.DocumentPickerResult
import shifa.doctor.utils.Money
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class PaymentDetailViewModelTest {
    private val created = mutableListOf<androidx.lifecycle.ViewModel>()
    private val calls = CopyOnWriteArrayList<String>() // "GET path", "POST path"

    // What the detail route answers: its status, the payment's own JSON fields, and an optional hold.
    private var detailStatus = HttpStatusCode.OK
    private var currency: String? = "UZS"
    private var receipt = """null"""
    private var canAttach = true
    private var refundable = 22_000_000L
    private var routes = """["CLINIC"]"""
    private var hold: CompletableDeferred<Unit>? = null
    private var receiptStatus = HttpStatusCode.OK

    private val detail
        get() =
            """{"ref":"PAY-102","number":102,"channel":"CLINIC","status":"PAID","amountMinor":30000000,""" +
                """"currency":${currency?.let { "\"$it\"" }},"patientName":"Dilnoza","receipt":$receipt,""" +
                """"canAttachReceipt":$canAttach,"refundableMinor":$refundable,"refundRoutes":$routes}"""

    private val client =
        createHttpClient(
            { null },
            MockEngine { req ->
                val path = req.url.encodedPath.removePrefix("/api/")
                calls += "${req.method.value} $path"
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                val pdf = headersOf(HttpHeaders.ContentType, "application/pdf")
                when {
                    path.endsWith("/receipt") && req.method == HttpMethod.Post -> respond("{}", HttpStatusCode.OK, json)
                    path.endsWith("/receipt") && !receiptStatus.isSuccess() -> fail(receiptStatus)
                    path.endsWith("/receipt") -> respond(byteArrayOf(1, 2, 3), receiptStatus, pdf)
                    else -> {
                        hold?.await()
                        if (detailStatus.isSuccess()) respond(detail, detailStatus, json) else fail(detailStatus)
                    }
                }
            },
        )
    private val tracker = RecordingTracker()
    private val clinic = MyClinic(1, "Shifa Demo Clinic", "Asia/Tashkent", "UZS", canAccessFinances = true)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() {
        created.stopAll()
        Dispatchers.resetMain()
    }

    private fun reads() = calls.count { it == "GET clinics/1/finance/payment-history/PAY-102" }

    private fun opened(): PaymentDetailViewModel =
        PaymentDetailViewModel(clinic, "PAY-102", FinancesRepository { client }, tracker).also {
            created += it
            it.open()
            waitFor { !it.state.value.loading }
        }

    private fun waitFor(check: () -> Boolean) {
        repeat(300) {
            if (check()) return
            Thread.sleep(10)
        }
        error("timed out")
    }

    private fun pdf(
        name: String = "scan.pdf",
        size: Int = 100,
    ) = DocumentPickerResult("content://x", name, ByteArray(size))

    @Test
    fun `the detail reads by reference`() {
        val classToTest = opened()
        assertThat(calls).containsExactly("GET clinics/1/finance/payment-history/PAY-102")
        assertThat(classToTest.state.value.payment?.ref).isEqualTo("PAY-102")
        assertThat(classToTest.state.value.zone).isEqualTo("Asia/Tashkent")
        assertThat(classToTest.state.value.refundEnabled).isTrue()
    }

    @Test
    fun `an unknown reference says not found`() {
        detailStatus = HttpStatusCode.NotFound
        val s = opened().state.value
        assertThat(s.notFound).isTrue()
        assertThat(s.payment).isNull()
        assertThat(s.offersRefund).isFalse()
    }

    @Test
    fun `a 403 goes to no access`() {
        detailStatus = HttpStatusCode.Forbidden
        assertThat(opened().state.value.forbidden).isTrue()
    }

    @Test
    fun `a clinic payment without a receipt offers Add receipt and an uploaded one offers Download`() {
        val without = opened().state.value
        assertThat(without.offersAddReceipt).isTrue()
        assertThat(without.offersDownload).isFalse()
        receipt = """{"fileName":"scan.pdf","contentType":"application/pdf","sizeBytes":100}"""
        val with = opened().state.value
        assertThat(with.offersAddReceipt).isFalse()
        assertThat(with.offersDownload).isTrue()
        canAttach = false
        receipt = "null"
        assertThat(opened().state.value.offersAddReceipt).isFalse() // an app payment takes none
    }

    @Test
    fun `a wrong type or a file over 10 MB is refused before any call`() {
        val classToTest = opened()
        classToTest.pickReceipt(pdf("notes.docx"))
        assertThat(classToTest.state.value.receiptError).isEqualTo(Res.string.financesReceiptWrongType)
        classToTest.pickReceipt(pdf(size = 10 * 1024 * 1024 + 1))
        assertThat(classToTest.state.value.receiptError).isEqualTo(Res.string.financesReceiptTooLarge)
        classToTest.pickReceipt(null) // cancelled
        assertThat(calls.none { it.startsWith("POST") }).isTrue()
    }

    @Test
    fun `a receipt upload reloads the detail`() {
        val classToTest = opened()
        classToTest.pickReceipt(pdf())
        waitFor { reads() == 2 && !classToTest.state.value.loading }
        assertThat(calls).contains("POST clinics/1/finance/payment-history/PAY-102/receipt")
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.financesReceiptAdded)
        assertThat(tracker.events).contains(FinancesEvents.ReceiptAttached("detail"))
    }

    @Test
    fun `after a receipt upload Add receipt stays off until the detail was read again`() {
        val classToTest = opened()
        detailStatus = HttpStatusCode.InternalServerError
        classToTest.pickReceipt(pdf())
        waitFor { reads() == 2 && !classToTest.state.value.loading }
        assertThat(classToTest.state.value.addReceiptEnabled).isFalse()
        classToTest.pickReceipt(pdf()) // ignored: no second upload against the old payment
        assertThat(calls.count { it.startsWith("POST") }).isEqualTo(1)

        detailStatus = HttpStatusCode.OK
        classToTest.load() // Retry
        waitFor { reads() == 3 && !classToTest.state.value.loading }
        assertThat(classToTest.state.value.addReceiptEnabled).isTrue()
    }

    @Test
    fun `a failed download says so and keeps the sheet`() {
        receipt = """{"fileName":"scan.pdf"}"""
        receiptStatus = HttpStatusCode.InternalServerError
        val classToTest = opened()
        classToTest.downloadReceipt()
        waitFor { !classToTest.state.value.receiptBusy }
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.financesReceiptDownloadFailed)
        assertThat(classToTest.state.value.download).isNull()
        assertThat(classToTest.state.value.payment).isNotNull()
        assertThat(classToTest.state.value.forbidden).isFalse()

        // The file is read and handed to the sheet, which can't save it.
        receiptStatus = HttpStatusCode.OK
        classToTest.downloadReceipt()
        waitFor { classToTest.state.value.download != null }
        val (name, bytes) = classToTest.state.value.download!!
        assertThat(name to bytes.size).isEqualTo("scan.pdf" to 3)
        assertThat(classToTest.state.value.refundEnabled).isFalse() // no refund while a receipt is busy
        classToTest.downloaded(null)
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.financesReceiptDownloadFailed)
        assertThat(classToTest.state.value.receiptBusy).isFalse()

        classToTest.downloadReceipt()
        waitFor { classToTest.state.value.download != null }
        classToTest.downloaded("scan (1).pdf")
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.financesReceiptSaved)
        assertThat(classToTest.state.value.banner?.args).containsExactly("scan (1).pdf")
        assertThat(classToTest.state.value.download).isNull()
    }

    @Test
    fun `a reopened sheet starts afresh and drops a receipt read while it was closed`() {
        detailStatus = HttpStatusCode.NotFound
        val classToTest = opened()
        assertThat(classToTest.state.value.notFound).isTrue()
        detailStatus = HttpStatusCode.InternalServerError
        classToTest.open()
        waitFor { reads() == 2 && !classToTest.state.value.loading }
        assertThat(classToTest.state.value.notFound).isFalse()
        assertThat(classToTest.state.value.error).isNotNull() // the new failure, with Retry

        detailStatus = HttpStatusCode.OK
        receipt = """{"fileName":"scan.pdf"}"""
        classToTest.load()
        waitFor { reads() == 3 && !classToTest.state.value.loading }
        classToTest.downloadReceipt()
        waitFor { classToTest.state.value.download != null }
        classToTest.forbidden()
        classToTest.open()
        assertThat(classToTest.state.value.download).isNull()
        assertThat(classToTest.state.value.receiptBusy).isFalse()
        assertThat(classToTest.state.value.forbidden).isFalse()
    }

    @Test
    fun `Refund shows only when the server allows it and something is left`() {
        assertThat(opened().state.value.offersRefund).isTrue()
        routes = "[]"
        assertThat(opened().state.value.offersRefund).isFalse()
        routes = """["CLINIC"]"""
        refundable = 0
        val nothingLeft = opened()
        assertThat(nothingLeft.state.value.offersRefund).isFalse()
        nothingLeft.refund()
        assertThat(nothingLeft.state.value.refunding).isFalse()
    }

    @Test
    fun `after a refund the detail is read again and the banner names the amount`() {
        val classToTest = opened()
        classToTest.refund()
        assertThat(classToTest.state.value.refunding).isTrue()
        classToTest.refunded(5_000_000)
        waitFor { reads() == 2 && !classToTest.state.value.loading }
        val s = classToTest.state.value
        assertThat(s.refunding).isFalse()
        assertThat(s.stale).isFalse()
        assertThat(s.banner?.text).isEqualTo(Res.string.financesRefunded)
        assertThat(s.banner?.args).containsExactly(Money.format(5_000_000, "UZS"), "Dilnoza", "#PAY-102").inOrder()
    }

    @Test
    fun `going back from the refund step reads the detail again`() {
        val classToTest = opened()
        classToTest.refund()
        classToTest.backFromRefund()
        waitFor { reads() == 2 && !classToTest.state.value.loading }
        assertThat(classToTest.state.value.refunding).isFalse()
    }

    @Test
    fun `after going back from the refund step Refund stays off until the detail was read again`() {
        val classToTest = opened()
        classToTest.refund()
        hold = CompletableDeferred()
        classToTest.backFromRefund()
        waitFor { reads() == 2 }
        assertThat(classToTest.state.value.stale).isTrue()
        assertThat(classToTest.state.value.refundEnabled).isFalse()
        classToTest.refund()
        assertThat(classToTest.state.value.refunding).isFalse()
        hold?.complete(Unit)
        waitFor { !classToTest.state.value.loading }
        assertThat(classToTest.state.value.refundEnabled).isTrue()
    }

    @Test
    fun `a failed read after the refund step keeps the payment on screen, offers Retry and keeps Refund off`() {
        val classToTest = opened()
        classToTest.refund()
        detailStatus = HttpStatusCode.InternalServerError
        classToTest.backFromRefund()
        waitFor { reads() == 2 && !classToTest.state.value.loading }
        val s = classToTest.state.value
        assertThat(s.payment?.ref).isEqualTo("PAY-102")
        assertThat(s.error).isNotNull()
        assertThat(s.refundEnabled).isFalse()
        classToTest.refund()
        assertThat(classToTest.state.value.refunding).isFalse()

        detailStatus = HttpStatusCode.OK
        classToTest.load() // Retry
        waitFor { reads() == 3 && !classToTest.state.value.loading }
        assertThat(classToTest.state.value.error).isNull()
        assertThat(classToTest.state.value.refundEnabled).isTrue()
    }

    @Test
    fun `a payment without a currency shows a dash and no Refund`() {
        currency = null
        val s = opened().state.value
        assertThat(moneyText(s.payment!!.amountMinor, s.payment.currency)).isEqualTo("—")
        assertThat(s.offersRefund).isFalse()
    }

    @Test
    fun `a 403 in the refund step goes to no access`() {
        val classToTest = opened()
        classToTest.refund()
        classToTest.forbidden() // RefundStep's onForbidden
        assertThat(classToTest.state.value.forbidden).isTrue()
        assertThat(classToTest.state.value.refunding).isFalse()
    }
}

// An error answer as the backend sends it: the status and a code in a JSON body.
private fun MockRequestHandleScope.fail(status: HttpStatusCode) =
    respond("""{"status":${status.value},"code":"X"}""", status, headersOf(HttpHeaders.ContentType, "application/json"))
