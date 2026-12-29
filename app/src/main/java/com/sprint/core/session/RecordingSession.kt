package com.sprint.core.session

sealed interface SessionState {
    data class Preparing(val secondsLeft: Int) : SessionState
    data object Recording : SessionState
    data object ReadyToAnalyze : SessionState
    data object Cancelled : SessionState
}

sealed interface SessionEvent {
    data object Tick : SessionEvent
    data object CountdownFinished : SessionEvent
    data object PersonCrossed : SessionEvent
    data object UserStopped : SessionEvent
    data object WindowFinished : SessionEvent
    data object Cancel : SessionEvent
}

fun transition(state: SessionState, event: SessionEvent): SessionState = when (state) {
    is SessionState.Preparing -> when (event) {
        SessionEvent.Tick -> {
            if (state.secondsLeft <= 0) {
                illegalInState(state, event)
            }
            SessionState.Preparing(state.secondsLeft - 1)
        }
        SessionEvent.CountdownFinished -> {
            if (state.secondsLeft != 0) {
                illegalInState(state, event)
            }
            SessionState.Recording
        }
        SessionEvent.Cancel -> SessionState.Cancelled
        SessionEvent.PersonCrossed,
        SessionEvent.UserStopped,
        SessionEvent.WindowFinished,
        -> illegalInState(state, event)
    }
    SessionState.Recording -> when (event) {
        SessionEvent.PersonCrossed -> SessionState.Recording
        SessionEvent.UserStopped,
        SessionEvent.WindowFinished,
        -> SessionState.ReadyToAnalyze
        SessionEvent.Cancel -> SessionState.Cancelled
        SessionEvent.Tick,
        SessionEvent.CountdownFinished,
        -> illegalInState(state, event)
    }
    SessionState.ReadyToAnalyze -> illegalInState(state, event)
    SessionState.Cancelled -> illegalInState(state, event)
}

private fun illegalInState(state: SessionState, event: SessionEvent): Nothing {
    throw IllegalStateException("Event $event is not allowed in state $state")
}

class RecordingSession(countdownSeconds: Int) {
    init {
        require(countdownSeconds >= 0) { "Countdown cannot be negative" }
    }

    var state: SessionState = SessionState.Preparing(countdownSeconds)
        private set

    fun dispatch(event: SessionEvent): SessionState {
        val next = transition(state, event)
        state = next
        return next
    }
}
