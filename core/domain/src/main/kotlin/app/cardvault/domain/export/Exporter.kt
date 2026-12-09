package app.cardvault.domain.export

import java.io.OutputStream

enum class ExportFormat(val extension: String, val mimeType: String) {
    JSON("json", "application/json"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
}

/** Writes collections to a file. JSON and Excel implementations arrive in Phase 3. */
interface Exporter {
    val format: ExportFormat
    suspend fun export(collectionIds: List<String>, out: OutputStream)
}
