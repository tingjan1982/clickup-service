package ui.clickupservice.sheet

import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.testing.http.MockHttpTransport
import com.google.api.client.testing.http.MockLowLevelHttpRequest
import com.google.api.client.testing.http.MockLowLevelHttpResponse
import com.google.api.services.sheets.v4.Sheets
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.*
import ui.clickupservice.shared.GoogleApiUtils
import ui.clickupservice.sheet.service.GoogleSheetTableService
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GoogleSheetTableServiceTest {
    private val helper = mock(GoogleApiUtils::class.java)
    private val service = GoogleSheetTableService(helper)
    private val json = GsonFactory.getDefaultInstance()
    private lateinit var request: MockLowLevelHttpRequest
    private lateinit var method: String

    private fun respond(body: String, status: Int = 200) {
        val transport = object : MockHttpTransport() {
            override fun buildRequest(method: String, url: String): MockLowLevelHttpRequest {
                this@GoogleSheetTableServiceTest.method = method
                request = MockLowLevelHttpRequest(url).setResponse(
                    MockLowLevelHttpResponse().setContentType("application/json")
                        .setStatusCode(status).setContent(body)
                )
                return request
            }
        }
        `when`(helper.getSheetService()).thenReturn(
            Sheets.Builder(transport, json, null).setApplicationName("test").build()
        )
    }

    private fun requestBody(): Map<*, *> = json.fromString(request.contentAsString, Map::class.java)

    @Test
    fun `insert appends rows as literal values by default`() {
        respond("""{"updates":{"updatedRows":2}}""")
        val rows = listOf(listOf<Any>("=literal", 12, true), listOf<Any>("second", "", false))
        assertEquals(2, service.insert("spreadsheet", "Transactions!A2:C", rows))
        assertEquals("POST", method)
        assertTrue(request.url.contains(":append"))
        assertTrue(request.url.contains("insertDataOption=INSERT_ROWS"))
        assertTrue(request.url.contains("valueInputOption=RAW"))
        val body = requestBody()
        assertEquals("ROWS", body["majorDimension"])
        val values = body["values"] as List<*>
        assertEquals("=literal", (values[0] as List<*>)[0])
        assertEquals("", (values[1] as List<*>)[1])
    }

    @Test
    fun `update supports user entered values and explicit blank cells`() {
        respond("""{"updatedRows":1}""")
        assertEquals(1, service.update("spreadsheet", "Transactions!A3:B3",
            listOf(listOf("=SUM(A1:A2)", "")), GoogleSheetTableService.ValueInputOption.USER_ENTERED))
        assertEquals("PUT", method)
        assertTrue(request.url.contains("valueInputOption=USER_ENTERED"))
        assertEquals(listOf(listOf("=SUM(A1:A2)", "")), requestBody()["values"])
    }

    @Test
    fun `remove converts visible row numbers to zero based exclusive bounds`() {
        respond("{}")
        service.remove("spreadsheet", 42, startRow = 3, rowCount = 2)
        assertEquals("POST", method)
        assertTrue(request.url.endsWith(":batchUpdate"))
        val requests = requestBody()["requests"] as List<*>
        val deletion = (requests.single() as Map<*, *>)["deleteDimension"] as Map<*, *>
        val range = deletion["range"] as Map<*, *>
        assertEquals("ROWS", range["dimension"])
        assertEquals(42, (range["sheetId"] as Number).toInt())
        assertEquals(2, (range["startIndex"] as Number).toInt())
        assertEquals(4, (range["endIndex"] as Number).toInt())
    }

    @Test
    fun `clear uses value clearing rather than deleting rows`() {
        respond("{}")
        service.clear("spreadsheet", "Transactions!A3:C3")
        assertEquals("POST", method)
        assertTrue(request.url.endsWith(":clear"))
    }

    @Test
    fun `read returns empty list when the sheet has no values`() {
        respond("{}")
        assertEquals(emptyList(), service.read("spreadsheet", "Transactions!A2:C"))
        assertEquals("GET", method)
        assertTrue(request.url.contains("valueRenderOption=UNFORMATTED_VALUE"))
    }

    @Test
    fun `empty batches and invalid input make no API calls`() {
        assertEquals(0, service.insert("spreadsheet", "A2:C", emptyList()))
        assertEquals(0, service.update("spreadsheet", "A2:C", emptyList()))
        assertThrows<IllegalArgumentException> { service.read("", "A1") }
        assertThrows<IllegalArgumentException> { service.clear("spreadsheet", " ") }
        assertThrows<IllegalArgumentException> { service.insert("spreadsheet", "A1", listOf(emptyList())) }
        assertThrows<IllegalArgumentException> { service.remove("spreadsheet", 0, 0) }
        assertThrows<IllegalArgumentException> { service.remove("spreadsheet", 0, 1, 0) }
        assertThrows<IllegalArgumentException> { service.remove("spreadsheet", -1, 1) }
        assertThrows<ArithmeticException> { service.remove("spreadsheet", 0, Int.MAX_VALUE, 2) }
        verifyNoInteractions(helper)
    }

    @Test
    fun `API failures propagate to caller`() {
        respond("""{"error":{"code":400,"message":"Invalid range"}}""", 400)
        assertThrows<IOException> { service.update("spreadsheet", "bad", listOf(listOf("value"))) }
    }
}
