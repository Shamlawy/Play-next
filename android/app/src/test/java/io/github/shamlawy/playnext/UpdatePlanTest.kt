package io.github.shamlawy.playnext

import io.github.shamlawy.playnext.update.UpdatePlan
import io.github.shamlawy.playnext.update.UpdatePlan.Ask
import io.github.shamlawy.playnext.update.UpdatePlan.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePlanTest {
    /**
     * android-v1 looped (Oct 27): installed from Chrome, it waited for the background to install v2, where Android
     * can't show its one tap. A copy Play next didn't install itself never waits for the background.
     */
    @Test
    fun aCopyFromChromeNeverWaitsForTheBackground() {
        for (ask in Ask.entries) assertNotEquals("$ask", Next.WhenLeft, UpdatePlan.next(ask, selfOwned = false))
        assertEquals(Next.TapNextOpen, UpdatePlan.next(Ask.Background, selfOwned = false))
        assertEquals(Next.InstallNow, UpdatePlan.next(Ask.Check, selfOwned = false))
        assertEquals(Next.InstallNow, UpdatePlan.next(Ask.Install, selfOwned = false))
    }

    /** Once Play next installed its own copy, updates go in by themselves when the app is left; Install still installs now. */
    @Test
    fun aSelfInstalledCopyUpdatesWhenTheAppIsLeft() {
        assertEquals(Next.WhenLeft, UpdatePlan.next(Ask.Background, selfOwned = true))
        assertEquals(Next.WhenLeft, UpdatePlan.next(Ask.Check, selfOwned = true))
        assertEquals(Next.InstallNow, UpdatePlan.next(Ask.Install, selfOwned = true))
    }

    /**
     * #786 (android-v53, "the update to v54 hasn't installed after 3 opens"): a "when left" install came back wanting
     * Android's tap, and the next background check sent it to "when left" again, round and round. Once the tap is
     * wanted it waits for the owner; Check now and Install still install at once.
     */
    @Test
    fun aWantedTapIsNeverSentBackToTheBackground() {
        assertEquals(Next.TapNextOpen, UpdatePlan.next(Ask.Background, selfOwned = true, tapWanted = true))
        assertEquals(Next.InstallNow, UpdatePlan.next(Ask.Check, selfOwned = true, tapWanted = true))
        assertEquals(Next.InstallNow, UpdatePlan.next(Ask.Install, selfOwned = true, tapWanted = true))
        assertEquals(Next.TapNextOpen, UpdatePlan.next(Ask.Background, selfOwned = false, tapWanted = true))
    }

    /** The open asked once per version before #786; now it asks again once an hour has passed, never on every return. */
    @Test
    fun anOpenAsksForTheTapAgainAfterAnHour() {
        val t = 1_800_000_000_000L
        assertTrue(UpdatePlan.askAgain(tap = 54, asked = 0, askedAt = 0L, now = t))
        assertFalse(UpdatePlan.askAgain(tap = 54, asked = 54, askedAt = t, now = t + 5 * 60_000L))
        assertTrue(UpdatePlan.askAgain(tap = 54, asked = 54, askedAt = t, now = t + UpdatePlan.ASK_GAP))
        assertTrue(UpdatePlan.askAgain(tap = 55, asked = 54, askedAt = t, now = t + 1))
    }
}
