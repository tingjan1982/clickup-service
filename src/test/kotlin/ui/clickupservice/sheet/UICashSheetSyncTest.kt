package ui.clickupservice.sheet

import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.testing.http.MockHttpTransport
import com.google.api.client.testing.http.MockLowLevelHttpRequest
import com.google.api.client.testing.http.MockLowLevelHttpResponse
import com.google.api.services.sheets.v4.Sheets
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import ui.clickupservice.shared.GoogleApiUtils
import ui.clickupservice.shared.extension.toDate
import ui.clickupservice.sheet.service.UICashSheetService
import ui.clickupservice.taskreminder.data.LoanTask
import ui.clickupservice.taskreminder.data.PaymentTask
import ui.clickupservice.taskreminder.data.Tasks
import ui.clickupservice.taskreminder.service.TaskService
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals

class UICashSheetSyncTest {
    private val taskService = mock(TaskService::class.java)
    private val googleApiUtils = mock(GoogleApiUtils::class.java)
    private val service = UICashSheetService(taskService, googleApiUtils)
    private val json = GsonFactory.getDefaultInstance()
    private val writes = mutableListOf<MockLowLevelHttpRequest>()

    @ParameterizedTest
    @ValueSource(ints = [13, 20])
    fun `paid payment and loan update their actual rows when named range moves`(firstRow: Int) {
        `when`(taskService.getPlannedPaymentTasks()).thenReturn(listOf(
            PaymentTask(task("payment"), PaymentTask.Type.EXPENSE, BigDecimal("100.00"))
        ))
        `when`(taskService.getLoanTasks()).thenReturn(listOf(
            LoanTask(task("loan"), BigDecimal("100000"), BigDecimal("200.00"), "CBA")
        ))
        respond(firstRow, listOf(
            listOf("Expense", "01/11/2026", "100", "BAB", "SCHEDULED", "payment", "payment"),
            emptyList(),
            listOf("Interest", "01/11/2026", "200", "BAB", "SCHEDULED", "100000", "loan")
        ))

        assertEquals(2 to 0, service.syncPlannedPayments())

        val request = writes.single()
        val body = json.fromString(request.contentAsString, Map::class.java)
        val updates = body["data"] as List<*>
        assertEquals(listOf("'Cashflow Planning'!A$firstRow", "'Cashflow Planning'!A${firstRow + 2}"),
            updates.map { (it as Map<*, *>)["range"] })
        val rows = updates.map { ((it as Map<*, *>)["values"] as List<*>).single() as List<*> }
        assertEquals(listOf("PAID", "PAID"), rows.map { it[4] })
        assertEquals(listOf("payment", "loan"), rows.map { it[6] })
    }

    @Test
    fun `all unpaid occurrences of the same task are refreshed without appending duplicates`() {
        `when`(taskService.getPlannedPaymentTasks()).thenReturn(listOf(
            PaymentTask(task("payment"), PaymentTask.Type.INSURANCE, BigDecimal("17493.23"))
        ))
        respond(1914, listOf(
            listOf("Insurance", "12/12/2026", "17493.23", "BAB", "PAID", "payment", "payment"),
            listOf("Insurance", "12/12/2026", "17493.23", "BAB", "SCHEDULED", "payment", "payment"),
            listOf("Insurance", "12/12/2026", "17493.23", "BAB", "SCHEDULED", "payment", "payment")
        ))

        assertEquals(2 to 0, service.syncPlannedPayments())

        val body = json.fromString(writes.single().contentAsString, Map::class.java)
        val updates = body["data"] as List<*>
        assertEquals(listOf("'Cashflow Planning'!A1915", "'Cashflow Planning'!A1916"),
            updates.map { (it as Map<*, *>)["range"] })
        updates.forEach {
            val row = ((it as Map<*, *>)["values"] as List<*>).single() as List<*>
            assertEquals("PAID", row[4])
            assertEquals("payment", row[6])
        }
    }

    @Test
    fun `already paid rows are not rewritten or appended`() {
        `when`(taskService.getPlannedPaymentTasks()).thenReturn(listOf(
            PaymentTask(task("payment"), PaymentTask.Type.EXPENSE, BigDecimal("100.00"))
        ))
        respond(13, listOf(
            listOf("Expense", "01/11/2026", "100", "BAB", "PAID", "payment", "payment")
        ))

        assertEquals(0 to 0, service.syncPlannedPayments())
        assertEquals(0, writes.size)
    }

    private fun respond(firstRow: Int, rows: List<List<Any>>) {
        val transport = object : MockHttpTransport() {
            override fun buildRequest(method: String, url: String): MockLowLevelHttpRequest {
                val body = if (method == "GET") {
                    json.toString(mapOf("range" to "'Cashflow Planning'!A$firstRow:G${firstRow + 100}", "values" to rows))
                } else {
                    check(url.endsWith("/values:batchUpdate")) { "Unexpected write: $method $url" }
                    """{"totalUpdatedRows":2}"""
                }
                return MockLowLevelHttpRequest(url).setResponse(
                    MockLowLevelHttpResponse().setContentType("application/json").setContent(body)
                ).also { if (method != "GET") writes.add(it) }
            }
        }
        `when`(googleApiUtils.getSheetService()).thenReturn(
            Sheets.Builder(transport, json, null).setApplicationName("test").build()
        )
    }

    private fun task(id: String) = Tasks.Task(
        id = id, name = id, dueDate = LocalDate.of(2026, 11, 1).toDate(),
        taskStatus = "paid", tags = listOf(Tasks.Task.Tag("bab")), customFields = emptyList()
    )
}
