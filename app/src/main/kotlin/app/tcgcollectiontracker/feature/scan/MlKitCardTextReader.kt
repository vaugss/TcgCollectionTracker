package app.tcgcollectiontracker.feature.scan

import app.tcgcollectiontracker.domain.game.CardRecognizerHints.Region
import app.tcgcollectiontracker.domain.scan.CardTextReader
import app.tcgcollectiontracker.domain.scan.ScanImage
import app.tcgcollectiontracker.domain.scan.TextLine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** On-device text recognition with ML Kit (Latin script; the model ships inside the app). */
class MlKitCardTextReader : CardTextReader {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override suspend fun read(image: ScanImage): List<TextLine> {
        val bitmap = (image as BitmapScanImage).bitmap
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val text = suspendCancellableCoroutine { cont ->
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { cont.resume(it) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }
        return text.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                val b = line.boundingBox ?: return@mapNotNull null
                TextLine(line.text, Region(b.left / w, b.top / h, b.right / w, b.bottom / h))
            }
        }
    }
}
