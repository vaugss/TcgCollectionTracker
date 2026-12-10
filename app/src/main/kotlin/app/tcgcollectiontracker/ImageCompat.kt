package app.tcgcollectiontracker

/** Card images in formats phones decode badly, swapped for ones they decode well. */
object ImageCompat {
    /**
     * Lorcast serves AVIF. Android decodes it only from 12 on, and through the AV1 video decoder,
     * which a list of cards overwhelms: many thumbnails stay blank. The same card's JPG (about
     * 150 KB, https://lorcast.com/docs/api/images) always works, so it is used instead.
     */
    fun decodable(url: String): String {
        if (!url.startsWith("https://cards.lorcast.io/") || ".avif" !in url) return url
        return url.replace(Regex("""/digital/(small|normal|large)/"""), "/digital/full/").replace(".avif", ".jpg")
    }
}
