package app.tcgcollectiontracker.domain.scan

import app.tcgcollectiontracker.domain.game.CardRecognizerHints

/** Re-ranks recognition candidates by comparing the scan's artwork with each printing's art. */
interface ArtMatcher {
    suspend fun rerank(image: ScanImage, hints: CardRecognizerHints, result: RecognitionResult): RecognitionResult
}
