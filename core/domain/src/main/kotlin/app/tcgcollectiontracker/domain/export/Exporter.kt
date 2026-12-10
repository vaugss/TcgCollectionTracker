package app.tcgcollectiontracker.domain.export

import java.io.OutputStream

enum class ExportFormat(val extension: String, val mimeType: String) {
    JSON("json", "application/json"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    CSV("csv", "text/csv"),
}

/** Writes collections to a file. */
interface Exporter {
    val format: ExportFormat
    suspend fun export(collectionIds: List<String>, out: OutputStream)
}
