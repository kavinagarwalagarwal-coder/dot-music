package com.dotmusic.app

/**
 * What the end card knows about the call's recording, and when it may close.
 *
 * Kept away from the screen so the timing rules — a recording asked for in the call's last second,
 * an outcome that lands after the card is already up, a start that failed — can be tested on the
 * JVM instead of on a phone. The screen owns the animation; this owns the decisions.
 */
class EndCardState {
    /** A recording belongs to this call, even if its file has not been written yet. */
    var recordingAtEnd = false
        private set

    /** The recorder has said whether the last file was kept. */
    var savedKnown = false
        private set

    /** The last file can be played back, so the card may say RECORDED. */
    var saved = false
        private set

    /** The card has been put on screen; late answers must not create a second one. */
    var shown = false
        private set

    /** REC was tapped: the service may not have opened its file yet, but the call has a recording. */
    fun asked() {
        recordingAtEnd = true
    }

    /** The recorder is writing. A new file clears whatever the previous one said. */
    fun started() {
        recordingAtEnd = true
        savedKnown = false
        saved = false
    }

    /** The recorder stopped; [kept] is whether it wrote a file Android can play back. */
    fun stopped(kept: Boolean) {
        savedKnown = true
        if (kept) saved = true
    }

    /** The line is gone: latch from the recorder's live state rather than the last one-second tick. */
    fun ended(recording: Boolean) {
        if (recording) recordingAtEnd = true
    }

    /** The card must stay up for an answer it does not have yet. */
    fun waiting(): Boolean = recordingAtEnd && !savedKnown

    fun markShown() {
        shown = true
    }

    /** Another call has taken the screen: nothing here applies to it. */
    fun reset() {
        recordingAtEnd = false
        savedKnown = false
        saved = false
        shown = false
    }
}
