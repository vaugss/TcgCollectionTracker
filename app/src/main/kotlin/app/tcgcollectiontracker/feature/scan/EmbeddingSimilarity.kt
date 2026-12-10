package app.tcgcollectiontracker.feature.scan

import android.content.Context
import android.util.LruCache
import app.tcgcollectiontracker.domain.game.CardRecognizerHints
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.scan.CardImageSource
import app.tcgcollectiontracker.domain.scan.PrintingSimilarity
import app.tcgcollectiontracker.domain.scan.ScanImage
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.Embedding
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imageembedder.ImageEmbedder
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [PrintingSimilarity] from an on-device image model (MediaPipe Image Embedder, MobileNet-V3
 * Small): each picture becomes a vector of features, and printings whose catalog image lands
 * closest to the scan (cosine similarity) look most alike. Catalog vectors are kept by printing.
 */
class EmbeddingSimilarity(
    private val context: Context,
    private val images: CardImageSource,
) : PrintingSimilarity {
    private val lock = Mutex()
    private var embedder: ImageEmbedder? = null
    private val cache = LruCache<String, Embedding>(400)

    override suspend fun similarity(scan: ScanImage, hints: CardRecognizerHints, printings: List<Card>): Map<String, Double> {
        val mine = embed(scan) ?: return emptyMap()
        return printings.distinctBy { it.printingId }.mapNotNull { card ->
            val theirs = cache.get(card.printingId) ?: card.images.normal
                ?.let { url -> runCatching { images.load(url) }.getOrNull() }
                ?.let { embed(it) }
                ?.also { cache.put(card.printingId, it) }
            theirs?.let { card.printingId to ImageEmbedder.cosineSimilarity(mine, it) }
        }.toMap()
    }

    /** The image's feature vector; null if the model could not run. The model is not thread-safe. */
    suspend fun embed(image: ScanImage): Embedding? {
        val bitmap = (image as? BitmapScanImage)?.bitmap ?: return null
        return lock.withLock {
            runCatching {
                val e = embedder ?: create().also { embedder = it }
                e.embed(BitmapImageBuilder(bitmap).build()).embeddingResult().embeddings().first()
            }.getOrNull()
        }
    }

    private fun create(): ImageEmbedder = ImageEmbedder.createFromOptions(
        context,
        ImageEmbedder.ImageEmbedderOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL).build())
            .setRunningMode(RunningMode.IMAGE)
            .setL2Normalize(true)
            .build(),
    )

    companion object {
        const val MODEL = "ml/mobilenet_v3_small.tflite"
    }
}
