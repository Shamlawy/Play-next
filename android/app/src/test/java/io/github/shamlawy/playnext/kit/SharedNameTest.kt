package io.github.shamlawy.playnext.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `shName`'s answers for what phones share (made-up games; the repo is public). */
class SharedNameTest {
    @Test fun storeLinksNameTheGameByTheirAddress() {
        assertEquals(Shared("Lantern Hollow", 123450), SharedName.of(null, "Check this out https://store.steampowered.com/app/123450/Lantern_Hollow/"))
        assertEquals(Shared("paper kingdom"), SharedName.of("", "https://rawg.io/games/paper-kingdom"))
        assertEquals(Shared("copper meadow"), SharedName.of(null, "https://www.nintendo.com/us/store/products/copper-meadow-switch/"))
    }

    @Test fun wordsLoseLinksTrailersAndTags() {
        assertEquals(Shared("Starfall Lantern"), SharedName.of("Starfall Lantern - Official Launch Trailer | PS5 Games", "https://youtu.be/x"))
        assertEquals(Shared("Quiet Orbit"), SharedName.of(null, "Quiet Orbit on Steam #indie @studio https://example.com/q"))
        // a Steam link without a name in its address keeps its id with the words
        assertEquals(Shared("Ninefold Gate", 777), SharedName.of("Ninefold Gate", "https://store.steampowered.com/app/777"))
    }

    /** What the stores' own page titles look like (Android's additions: a bare link's page is asked for its title). */
    @Test fun storePageTitlesLoseTheStore() {
        assertEquals(Shared("Copper Meadow"), SharedName.of("Copper Meadow - PS4 & PS5 Games | PlayStation (US)", null))
        assertEquals(Shared("Copper Meadow"), SharedName.of("Buy Copper Meadow | Xbox", null))
        assertEquals(Shared("Copper Meadow"), SharedName.of("Save 40% on Copper Meadow on Steam", null))
        assertEquals("a game that starts with those words keeps them", Shared("Buy Me a Lantern"), SharedName.of("Buy Me a Lantern", null))
        assertEquals("nothing left hanging where the trailer was", Shared("Copper Meadow"), SharedName.of("Copper Meadow | Announce Trailer", null))
    }

    @Test fun theLinkInWhatWasHandedOver() {
        assertEquals("https://example.com/q", Handed("", "Look (https://example.com/q).").link)
        assertNull(Handed("Copper Meadow", "").link)
        assertNull(Handed.of(" ", null))
    }

    @Test fun nothingToNameIsNothing() {
        assertNull(SharedName.of(null, "https://example.com/only-a-link"))
        assertNull(SharedName.of(null, null))
    }
}
