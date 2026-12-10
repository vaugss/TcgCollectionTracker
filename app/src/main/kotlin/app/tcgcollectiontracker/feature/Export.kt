package app.tcgcollectiontracker.feature

import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.export.ExportFormat
import app.tcgcollectiontracker.domain.export.Exporter
import java.io.OutputStream
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The export formats offered, in menu order, with their menu texts. */
val EXPORT_FORMATS = listOf(
    ExportFormat.CSV to R.string.export_csv,
    ExportFormat.XLSX to R.string.export_xlsx,
    ExportFormat.JSON to R.string.export_json,
)

/** Writes [collectionIds] with the exporter for [format] to [out]; returns whether it worked. */
suspend fun List<Exporter>.exportTo(format: ExportFormat, collectionIds: List<String>, out: () -> OutputStream?): Boolean =
    try {
        val exporter = first { it.format == format }
        withContext(Dispatchers.IO) {
            checkNotNull(out()) { "Could not open the file" }.use { exporter.export(collectionIds, it) }
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("Export", "export failed", e)
        false
    }

/** A file name for an export: [name] made safe for file systems, today's date and the format's extension. */
fun exportFileName(name: String, format: ExportFormat): String {
    val safe = name.replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "collection" }
    return "$safe-${LocalDate.now()}.${format.extension}"
}

/**
 * One system "save as" picker per format (the picker needs the file type up front). Returns a
 * function that opens the picker for a format with a suggested file name; [onPicked] gets where
 * the user chose to save.
 */
@Composable
fun rememberExportPicker(onPicked: (ExportFormat, Uri) -> Unit): (ExportFormat, String) -> Unit {
    val launchers = ExportFormat.entries.associateWith { format ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mimeType)) { uri ->
            if (uri != null) onPicked(format, uri)
        }
    }
    return { format, name -> launchers.getValue(format).launch(name) }
}

/** The export items of an overflow menu. */
@Composable
fun ExportMenuItems(enabled: Boolean, labelFor: (ExportFormat) -> Int = { f -> EXPORT_FORMATS.first { it.first == f }.second }, onClick: (ExportFormat) -> Unit) {
    for ((format, _) in EXPORT_FORMATS) {
        DropdownMenuItem(
            text = { Text(stringResource(labelFor(format))) },
            leadingIcon = {
                Icon(
                    when (format) {
                        ExportFormat.CSV -> Icons.Default.FileDownload
                        ExportFormat.XLSX -> Icons.Default.TableChart
                        ExportFormat.JSON -> Icons.Default.DataObject
                    },
                    null,
                )
            },
            enabled = enabled,
            onClick = { onClick(format) },
        )
    }
}
