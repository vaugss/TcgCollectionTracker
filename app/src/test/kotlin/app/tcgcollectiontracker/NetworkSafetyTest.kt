package app.tcgcollectiontracker

import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class NetworkSafetyTest {
    @Test fun `card images come only from the card sources' hosts, over https`() {
        assertTrue(NetworkSafety.isAllowedImage("https://cards.scryfall.io/normal/front/a.jpg"))
        assertTrue(NetworkSafety.isAllowedImage("https://assets.tcgdex.net/en/sv/1/high.webp"))
        assertTrue(NetworkSafety.isAllowedImage("https://cards.lorcast.io/card/digital/full/a.jpg"))
        assertTrue(NetworkSafety.isAllowedImage("https://legendstory-production-s3-public.s3.amazonaws.com/media/cards/large/a.webp"))
        assertFalse(NetworkSafety.isAllowedImage("http://cards.scryfall.io/a.jpg"))
        assertFalse(NetworkSafety.isAllowedImage("https://evil.example/a.jpg"))
        assertFalse(NetworkSafety.isAllowedImage("https://scryfall.io.evil.example/a.jpg"))
        assertFalse(NetworkSafety.isAllowedImage("https://evilscryfall.io/a.jpg"))
        assertFalse(NetworkSafety.isAllowedImage("https://other-bucket.s3.amazonaws.com/a.jpg"))
        assertFalse(NetworkSafety.isAllowedImage("file:///data/data/x"))
    }
}
