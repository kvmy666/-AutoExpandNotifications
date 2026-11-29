package io.github.kvmy666.autoexpand.report

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleLivenessHintTest {

    @Test
    fun noHintOnTheFirstUnansweredBoot() {
        assertFalse(ModuleLivenessHint.shouldShow(
            firstUnansweredBoot = 41, currentBoot = 41, answered = false,
        ))
    }

    @Test
    fun hintAppearsAfterABootWithNoAnswer() {
        assertTrue(ModuleLivenessHint.shouldShow(
            firstUnansweredBoot = 41, currentBoot = 42, answered = false,
        ))
    }

    @Test
    fun anAnswerClearsTheHint() {
        assertFalse(ModuleLivenessHint.shouldShow(
            firstUnansweredBoot = 41, currentBoot = 42, answered = true,
        ))
    }

    @Test
    fun anUnknownBootNeverShowsTheHint() {
        assertFalse(ModuleLivenessHint.shouldShow(
            firstUnansweredBoot = -1, currentBoot = 42, answered = false,
        ))
        assertFalse(ModuleLivenessHint.shouldShow(
            firstUnansweredBoot = 41, currentBoot = -1, answered = false,
        ))
    }
}
