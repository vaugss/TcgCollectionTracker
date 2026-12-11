package app.tcgcollectiontracker.domain.net

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Store links for a card's price, without the referral and tracking parameters the card data
 * sources add (they name the source, which the app doesn't show). The rest of the address is
 * kept as it is.
 */
object PriceLinks {
    /** Query parameters dropped: campaign tags and the sources' referral and affiliate ids. */
    private val TRACKING = setOf(
        "referrer", "ref", "affiliate_id", "affiliate", "partner", "partner_id",
        "subid", "subid1", "subid2", "subid3", "irclickid", "irgwc", "clickid", "gclid", "fbclid",
    )

    /** Affiliate redirect hosts: the real address is in their `u` parameter. */
    private val REDIRECTS = setOf("partner.tcgplayer.com")

    fun clean(url: String?): String? {
        if (url.isNullOrBlank()) return url
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        if (uri.host?.lowercase() in REDIRECTS) {
            val target = param(uri.rawQuery, "u")
            if (target != null && target.startsWith("https://")) return clean(target)
        }
        val query = uri.rawQuery ?: return url
        val kept = query.split('&').filter { part ->
            val name = decode(part.substringBefore('=')).lowercase()
            part.isNotEmpty() && !name.startsWith("utm_") && name !in TRACKING
        }
        if (kept.size == query.split('&').size) return url
        val head = url.substringBefore('?')
        val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
        return if (kept.isEmpty()) head + fragment else head + "?" + kept.joinToString("&") + fragment
    }

    private fun param(rawQuery: String?, name: String): String? = rawQuery?.split('&')
        ?.firstOrNull { decode(it.substringBefore('=')) == name }
        ?.substringAfter('=', "")
        ?.let(::decode)

    private fun decode(s: String) = runCatching { URLDecoder.decode(s, StandardCharsets.UTF_8) }.getOrDefault(s)
}
