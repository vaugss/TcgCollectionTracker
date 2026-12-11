package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.net.PriceLinks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PriceLinksTest {
    @Test fun `campaign and referral parameters are dropped, the rest is kept`() {
        assertEquals(
            "https://www.cardmarket.com/en/Magic/Products/Search?searchString=Sol+Ring",
            PriceLinks.clean("https://www.cardmarket.com/en/Magic/Products/Search?referrer=scryfall&searchString=Sol+Ring&utm_campaign=card_prices&utm_medium=text&utm_source=scryfall"),
        )
        assertEquals(
            "https://www.cardhoarder.com/cards/12345",
            PriceLinks.clean("https://www.cardhoarder.com/cards/12345?affiliate_id=scryfall&ref=card-profile&utm_campaign=affiliate&utm_medium=card&utm_source=scryfall"),
        )
        assertEquals("https://example.com/p?id=7#top", PriceLinks.clean("https://example.com/p?UTM_Source=x&id=7#top"))
    }

    @Test fun `affiliate redirects become the store's own address`() {
        assertEquals(
            "https://www.tcgplayer.com/product/12345?page=1",
            PriceLinks.clean("https://partner.tcgplayer.com/c/4931599/1830156/21018?subId1=api&u=https%3A%2F%2Fwww.tcgplayer.com%2Fproduct%2F12345%3Fpage%3D1%26utm_source%3Dscryfall"),
        )
    }

    @Test fun `clean links and odd values are left alone`() {
        assertEquals("https://www.tcgplayer.com/product/510153", PriceLinks.clean("https://www.tcgplayer.com/product/510153"))
        assertEquals("not a url", PriceLinks.clean("not a url"))
        assertNull(PriceLinks.clean(null))
    }
}
