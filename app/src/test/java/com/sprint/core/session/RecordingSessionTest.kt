package com.sprint.core.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class RecordingSessionTest {

    @Test
    fun `new session starts preparing with full countdown`() {
        val session = RecordingSession(countdownSeconds = 3)

        assertEquals(SessionState.Preparing(secondsLeft = 3), session.state)
    }

    @Test
    fun `countdownFinished from zero starts recording`() {
        val session = RecordingSession(countdownSeconds = 3)
        session.dispatch(SessionEvent.Tick)
        session.dispatch(SessionEvent.Tick)
        session.dispatch(SessionEvent.Tick)

        session.dispatch(SessionEvent.CountdownFinished)

        assertEquals(SessionState.Recording, session.state)
    }

    @Test
    fun `tick decrements preparing countdown`() {
        val session = RecordingSession(countdownSeconds = 2)

        session.dispatch(SessionEvent.Tick)

        assertEquals(SessionState.Preparing(secondsLeft = 1), session.state)
    }

    @Test
    fun `countdownFinished before countdown reaches zero is illegal`() {
        val session = RecordingSession(countdownSeconds = 2)

        assertThrowsIllegalState { session.dispatch(SessionEvent.CountdownFinished) }

        assertEquals(SessionState.Preparing(secondsLeft = 2), session.state)
    }

    @Test
    fun `tick at zero is illegal and still requires countdownFinished`() {
        val session = RecordingSession(countdownSeconds = 1)
        session.dispatch(SessionEvent.Tick)

        assertThrowsIllegalState { session.dispatch(SessionEvent.Tick) }

        assertEquals(SessionState.Preparing(secondsLeft = 0), session.state)
    }

    @Test
    fun `personCrossed during recording keeps recording`() {
        val session = recordingSession()

        session.dispatch(SessionEvent.PersonCrossed)
        session.dispatch(SessionEvent.PersonCrossed)

        assertEquals(SessionState.Recording, session.state)
    }

    @Test
    fun `personCrossed before recording is illegal`() {
        val session = RecordingSession(countdownSeconds = 1)

        assertThrowsIllegalState { session.dispatch(SessionEvent.PersonCrossed) }
    }

    @Test
    fun `userStopped during recording goes ready to analyze`() {
        val session = recordingSession()

        session.dispatch(SessionEvent.UserStopped)

        assertEquals(SessionState.ReadyToAnalyze, session.state)
    }

    @Test
    fun `windowFinished during recording goes ready to analyze`() {
        val session = recordingSession()

        session.dispatch(SessionEvent.WindowFinished)

        assertEquals(SessionState.ReadyToAnalyze, session.state)
    }

    @Test
    fun `userStopped before recording is illegal`() {
        val session = RecordingSession(countdownSeconds = 1)

        assertThrowsIllegalState { session.dispatch(SessionEvent.UserStopped) }
        assertThrowsIllegalState { session.dispatch(SessionEvent.WindowFinished) }
    }

    @Test
    fun `stop events after ready to analyze are illegal duplicates`() {
        val session = recordingSession()
        session.dispatch(SessionEvent.UserStopped)

        assertThrowsIllegalState { session.dispatch(SessionEvent.UserStopped) }
        assertThrowsIllegalState { session.dispatch(SessionEvent.WindowFinished) }
        assertThrowsIllegalState { session.dispatch(SessionEvent.CountdownFinished) }
        assertThrowsIllegalState { session.dispatch(SessionEvent.PersonCrossed) }
    }

    @Test
    fun `countdownFinished while already recording is illegal duplicate`() {
        val session = recordingSession()

        assertThrowsIllegalState { session.dispatch(SessionEvent.CountdownFinished) }
    }

    @Test
    fun `cancel from preparing goes cancelled`() {
        val session = RecordingSession(countdownSeconds = 5)

        session.dispatch(SessionEvent.Cancel)

        assertEquals(SessionState.Cancelled, session.state)
    }

    @Test
    fun `cancel from recording goes cancelled`() {
        val session = recordingSession()

        session.dispatch(SessionEvent.Cancel)

        assertEquals(SessionState.Cancelled, session.state)
    }

    @Test
    fun `cancelled is terminal`() {
        val session = recordingSession()
        session.dispatch(SessionEvent.Cancel)

        assertThrowsIllegalState { session.dispatch(SessionEvent.CountdownFinished) }
        assertThrowsIllegalState { session.dispatch(SessionEvent.PersonCrossed) }
        assertThrowsIllegalState { session.dispatch(SessionEvent.UserStopped) }
        assertThrowsIllegalState { session.dispatch(SessionEvent.WindowFinished) }
        assertThrowsIllegalState { session.dispatch(SessionEvent.Cancel) }
        assertEquals(SessionState.Cancelled, session.state)
    }

    @Test
    fun `pure transition function matches session dispatch`() {
        val state = transition(SessionState.Preparing(1), SessionEvent.Tick)

        assertEquals(SessionState.Preparing(0), state)
        assertSame(SessionState.Recording, transition(SessionState.Preparing(0), SessionEvent.CountdownFinished))
    }

    private fun recordingSession(): RecordingSession {
        val session = RecordingSession(countdownSeconds = 1)
        session.dispatch(SessionEvent.Tick)
        session.dispatch(SessionEvent.CountdownFinished)
        assertEquals(SessionState.Recording, session.state)
        return session
    }

    private fun assertThrowsIllegalState(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalStateException")
        } catch (expected: IllegalStateException) {
            // Expected.
        }
    }
}
