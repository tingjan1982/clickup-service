package ui.clickupservice.sheet.service

import com.google.api.services.sheets.v4.model.*
import org.springframework.stereotype.Service
import ui.clickupservice.shared.GoogleApiUtils

/**
 * Row-oriented operations for any spreadsheet. Ranges use A1 notation or named ranges.
 * Callers own column mapping, headers, and record matching; dates should be mapped to strings.
 * API failures propagate to the caller.
 */
@Service
class GoogleSheetTableService(private val googleApiUtils: GoogleApiUtils) {

    enum class ValueInputOption { RAW, USER_ENTERED }

    /** Reads stored values. Google Sheets omits empty trailing cells and rows. */
    fun read(spreadsheetId: String, range: String): List<List<Any>> {
        validateTarget(spreadsheetId, range)
        return googleApiUtils.getSheetService().spreadsheets().values()
            .get(spreadsheetId, range)
            .setMajorDimension("ROWS")
            .setValueRenderOption("UNFORMATTED_VALUE")
            .execute().getValues() ?: emptyList()
    }

    /**
     * Appends after the logical table found within [range], inserting rows as needed.
     * RAW preserves literal text; USER_ENTERED lets Sheets interpret formulas and dates.
     * Returns the number of rows written. An empty batch is a no-op.
     */
    fun insert(
        spreadsheetId: String,
        range: String,
        rows: List<List<Any>>,
        valueInputOption: ValueInputOption = ValueInputOption.RAW
    ): Int {
        validateTarget(spreadsheetId, range)
        validateRows(rows)
        if (rows.isEmpty()) return 0
        return googleApiUtils.getSheetService().spreadsheets().values()
            .append(spreadsheetId, range, values(rows))
            .setValueInputOption(valueInputOption.name)
            .setInsertDataOption("INSERT_ROWS")
            .execute().updates?.updatedRows ?: 0
    }

    /**
     * Writes rows starting at [range]. Cells outside the supplied values are unchanged;
     * use an empty string to erase a cell. Returns the number of rows written.
     */
    fun update(
        spreadsheetId: String,
        range: String,
        rows: List<List<Any>>,
        valueInputOption: ValueInputOption = ValueInputOption.RAW
    ): Int {
        validateTarget(spreadsheetId, range)
        validateRows(rows)
        if (rows.isEmpty()) return 0
        return googleApiUtils.getSheetService().spreadsheets().values()
            .update(spreadsheetId, range, values(rows))
            .setValueInputOption(valueInputOption.name)
            .execute().updatedRows ?: 0
    }

    /**
     * Deletes entire sheet rows, including cells outside the table, shifting later rows up.
     * [sheetId] is the numeric tab ID (gid), not the spreadsheet ID or tab name.
     * [startRow] is one-based, matching the row numbers displayed in Sheets.
     */
    fun remove(spreadsheetId: String, sheetId: Int, startRow: Int, rowCount: Int = 1) {
        require(spreadsheetId.isNotBlank()) { "spreadsheetId must not be blank" }
        require(sheetId >= 0) { "sheetId must not be negative" }
        require(startRow >= 1) { "startRow must be at least 1" }
        require(rowCount > 0) { "rowCount must be positive" }
        val endIndex = Math.addExact(startRow - 1, rowCount)
        val request = Request().setDeleteDimension(
            DeleteDimensionRequest().setRange(
                DimensionRange().setSheetId(sheetId).setDimension("ROWS")
                    .setStartIndex(startRow - 1).setEndIndex(endIndex)
            )
        )
        googleApiUtils.getSheetService().spreadsheets()
            .batchUpdate(spreadsheetId, BatchUpdateSpreadsheetRequest().setRequests(listOf(request)))
            .execute()
    }

    /** Clears only values in [range], preserving formatting and surrounding table cells. */
    fun clear(spreadsheetId: String, range: String) {
        validateTarget(spreadsheetId, range)
        googleApiUtils.getSheetService().spreadsheets().values()
            .clear(spreadsheetId, range, ClearValuesRequest()).execute()
    }

    private fun values(rows: List<List<Any>>) = ValueRange().setMajorDimension("ROWS").setValues(rows)

    private fun validateTarget(spreadsheetId: String, range: String) {
        require(spreadsheetId.isNotBlank()) { "spreadsheetId must not be blank" }
        require(range.isNotBlank()) { "range must not be blank" }
    }

    private fun validateRows(rows: List<List<Any>>) {
        require(rows.all { it.isNotEmpty() }) { "Rows must contain at least one cell" }
        require(rows.all { row -> row.all { it is String || it is Number || it is Boolean } }) {
            "Cells must be strings, numbers, or booleans; convert dates and domain objects before writing"
        }
    }
}
