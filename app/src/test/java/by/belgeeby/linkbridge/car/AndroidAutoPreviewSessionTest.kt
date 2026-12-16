package by.belgeeby.linkbridge.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidAutoPreviewSessionTest {
    private var now = 100L
    private val session = AndroidAutoPreviewSession { now }

    @Test
    fun previewWidthStaysStableAfterTicketConsumptionAndClearsOnCancel() {
        session.request(1920)
        assertEquals(1920, session.activeWidth())
        val ticket = session.take()
        assertEquals(ticket, session.activeTicket())
        now += 120_001L
        assertEquals(1920, session.activeWidth())
        session.cancel()
        assertEquals(0, session.activeWidth())
        assertEquals(0L, session.activeTicket())
        session.request(1760)
        assertEquals(1760, session.activeWidth())
    }

    @Test
    fun unclaimedPreviewWidthExpiresAndReleaseClearsOwnership() {
        session.request(1920)
        now += 120_001L
        assertEquals(0, session.activeWidth())
        assertEquals(0L, session.activeTicket())
        session.request(1760)
        session.take()
        session.releaseOwnership()
        assertEquals(0, session.activeWidth())
    }

    @Test
    fun emptySessionHasNoTicketOrOwnership() {
        assertEquals(0L, session.take())
        assertFalse(session.isCurrent(0L))
        assertFalse(session.releaseOwnership())
    }

    @Test
    fun ticketCanBeTakenOnlyOnce() {
        session.request()
        val ticket = session.take()
        assertTrue(ticket != 0L)
        assertTrue(session.isCurrent(ticket))
        assertEquals(0L, session.take())
    }

    @Test
    fun pendingTicketExpiresAfterTwoMinutes() {
        session.request()
        now += 120_001L
        assertEquals(0L, session.take())
        assertEquals(0L, session.take())
    }

    @Test
    fun exactDeadlineRemainsValid() {
        session.request()
        now += 120_000L
        assertTrue(session.isCurrent(session.take()))
    }

    @Test
    fun newRequestInvalidatesPreviousTicket() {
        session.request()
        val first = session.take()
        session.request()
        assertFalse(session.isCurrent(first))
        assertTrue(session.isCurrent(session.take()))
    }

    @Test
    fun cancelClearsPendingTicketAndInvalidatesTakenTicket() {
        session.request()
        val ticket = session.take()
        session.cancel()
        assertFalse(session.isCurrent(ticket))
        session.request()
        session.cancel()
        assertEquals(0L, session.take())
    }

    @Test
    fun cancelPreservesOwnershipUntilExplicitRelease() {
        session.request()
        session.cancel()
        assertTrue(session.releaseOwnership())
        assertFalse(session.releaseOwnership())
    }
}
