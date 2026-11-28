package io.github.kvmy666.autoexpand.report

/** The user's answer to the automatic-report consent dialog. Absent means "not answered yet". */
enum class ConsentState { UNANSWERED, YES, NO }

/**
 * Pure consent rules from the field-logging non-negotiables.
 *
 * Automatic collection runs only after an explicit YES. A manual report is always allowed because
 * pressing Send is consent for that one report, even after an earlier NO. The dialog's buttons stay
 * locked for [COUNTDOWN_SECONDS] so a fast tap-through cannot be mistaken for consent.
 */
object ConsentGate {

    const val COUNTDOWN_SECONDS = 5

    fun shouldShow(state: ConsentState): Boolean = state == ConsentState.UNANSWERED

    fun enabled(state: ConsentState): Boolean = state == ConsentState.YES

    /** Manual reports are never blocked by an unanswered or negative automatic consent. */
    fun manualAllowed(@Suppress("UNUSED_PARAMETER") state: ConsentState): Boolean = true

    fun remaining(elapsedSeconds: Int): Int =
        (COUNTDOWN_SECONDS - elapsedSeconds).coerceIn(0, COUNTDOWN_SECONDS)

    fun buttonsEnabled(elapsedSeconds: Int): Boolean = remaining(elapsedSeconds) == 0

    fun answer(@Suppress("UNUSED_PARAMETER") current: ConsentState, allow: Boolean): ConsentState =
        if (allow) ConsentState.YES else ConsentState.NO
}
