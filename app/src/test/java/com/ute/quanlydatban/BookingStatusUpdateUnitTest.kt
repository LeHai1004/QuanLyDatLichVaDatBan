package com.ute.quanlydatban

import com.ute.quanlydatban.data.model.BookingStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingStatusUpdateUnitTest {

    @Test
    fun validFourStatusTransitions_areAllowed() {
        assertTrue(BookingStatus.PENDING.canTransitionTo(BookingStatus.WAITING))
        assertTrue(BookingStatus.PENDING.canTransitionTo(BookingStatus.CONFIRMED))
        assertTrue(BookingStatus.PENDING.canTransitionTo(BookingStatus.CANCELLED))

        assertTrue(BookingStatus.WAITING.canTransitionTo(BookingStatus.CONFIRMED))
        assertTrue(BookingStatus.WAITING.canTransitionTo(BookingStatus.CANCELLED))

        assertTrue(BookingStatus.CONFIRMED.canTransitionTo(BookingStatus.CHECKED_IN))
        assertTrue(BookingStatus.CONFIRMED.canTransitionTo(BookingStatus.CANCELLED))
    }

    @Test
    fun invalidOrSkippedTransitions_areBlocked() {
        assertFalse(BookingStatus.WAITING.canTransitionTo(BookingStatus.CHECKED_IN))
        assertFalse(BookingStatus.PENDING.canTransitionTo(BookingStatus.CHECKED_IN))

        assertFalse(BookingStatus.CONFIRMED.canTransitionTo(BookingStatus.WAITING))
        assertFalse(BookingStatus.CHECKED_IN.canTransitionTo(BookingStatus.WAITING))
        assertFalse(BookingStatus.CHECKED_IN.canTransitionTo(BookingStatus.CONFIRMED))
        assertFalse(BookingStatus.CHECKED_IN.canTransitionTo(BookingStatus.CANCELLED))
    }

    @Test
    fun selfTransitionsAndTerminalStates_areBlocked() {
        assertFalse(BookingStatus.WAITING.canTransitionTo(BookingStatus.WAITING))
        assertFalse(BookingStatus.CONFIRMED.canTransitionTo(BookingStatus.CONFIRMED))
        assertFalse(BookingStatus.CHECKED_IN.canTransitionTo(BookingStatus.CHECKED_IN))
        assertFalse(BookingStatus.CANCELLED.canTransitionTo(BookingStatus.CANCELLED))

        val terminalStatuses = listOf(
            BookingStatus.CANCELLED,
            BookingStatus.REJECTED,
            BookingStatus.EXPIRED,
            BookingStatus.NO_SHOW,
            BookingStatus.COMPLETED
        )
        val targets = listOf(
            BookingStatus.WAITING,
            BookingStatus.CONFIRMED,
            BookingStatus.CHECKED_IN,
            BookingStatus.CANCELLED
        )
        for (terminal in terminalStatuses) {
            for (target in targets) {
                assertFalse(terminal.canTransitionTo(target))
            }
        }
    }
}
