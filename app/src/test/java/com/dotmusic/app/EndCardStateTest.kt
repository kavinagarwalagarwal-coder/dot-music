package com.dotmusic.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndCardStateTest {
    @Test fun aRecordingStartedInTheLastSecondStillCounts() {
        val state = EndCardState()
        // The service has not opened a file yet, so the tick never saw a recording.
        state.asked()
        state.ended(recording = false)
        assertTrue(state.waiting())
        // The outcome arrives after the card is up: it gets its note and stops waiting.
        state.stopped(kept = true)
        assertFalse(state.waiting())
        assertTrue(state.saved)
    }

    @Test fun aKnownOutcomeNeverMakesTheCardWait() {
        val state = EndCardState()
        state.asked()
        state.started()
        state.stopped(kept = true)
        state.ended(recording = false)
        assertFalse(state.waiting())
        assertTrue(state.saved)
    }

    @Test fun aFailedStartIsNotARecording() {
        val state = EndCardState()
        state.asked()
        state.stopped(kept = false)
        state.ended(recording = false)
        assertFalse(state.waiting())
        assertFalse(state.saved)
    }

    @Test fun aLiveRecorderLatchesAtTheEndEvenWithoutAnAsk() {
        val state = EndCardState()
        // Started from the notification or a previous screen: only CallRecorder.active knows.
        state.ended(recording = true)
        assertTrue(state.waiting())
        state.stopped(kept = false)
        assertFalse(state.waiting())
        assertFalse(state.saved)
    }

    @Test fun aNewRecordingForgetsTheOldFile() {
        val state = EndCardState()
        state.started()
        state.stopped(kept = true)
        assertTrue(state.saved)
        state.started()
        assertFalse(state.saved)
        assertFalse(state.savedKnown)
        state.ended(recording = true)
        assertTrue(state.waiting())
    }

    @Test fun resetForgetsEverythingForTheNextCall() {
        val state = EndCardState()
        state.started()
        state.stopped(kept = true)
        state.markShown()
        state.reset()
        assertFalse(state.saved)
        assertFalse(state.savedKnown)
        assertFalse(state.recordingAtEnd)
        assertFalse(state.shown)
        assertFalse(state.waiting())
    }
}
