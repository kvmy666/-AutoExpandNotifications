package io.github.kvmy666.autoexpand.report

import android.content.Context
import android.provider.Settings

/**
 * One plain line for the home status area after a whole boot without a SystemUI answer.
 *
 * The first unanswered probe is anchored to the current boot id; the line appears only after the
 * boot id has advanced and the probe is still unanswered. A single successful answer clears it.
 * This is display-only: no notification, no new screen, no retry.
 */
object ModuleLivenessHint {

    private const val PREFS = "ae_liveness"
    private const val KEY_FIRST_UNANSWERED_BOOT = "first_unanswered_boot"

    fun recordProbe(context: Context, answered: Boolean): Boolean {
        val boot = currentBoot(context) ?: return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (answered) {
            prefs.edit().remove(KEY_FIRST_UNANSWERED_BOOT).apply()
            return false
        }
        val first = prefs.getInt(KEY_FIRST_UNANSWERED_BOOT, -1)
        if (first < 0) {
            prefs.edit().putInt(KEY_FIRST_UNANSWERED_BOOT, boot).apply()
            return false
        }
        return shouldShow(first, boot, answered = false)
    }

    fun shouldShow(context: Context): Boolean {
        val boot = currentBoot(context) ?: return false
        val first = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_FIRST_UNANSWERED_BOOT, -1)
        return shouldShow(first, boot, answered = false)
    }

    /** Pure rule: a real previous boot, a later boot, and still no answer. */
    fun shouldShow(firstUnansweredBoot: Int, currentBoot: Int, answered: Boolean): Boolean =
        !answered && firstUnansweredBoot > 0 && currentBoot > firstUnansweredBoot

    private fun currentBoot(context: Context): Int? = try {
        Settings.Global.getInt(context.contentResolver, "boot_count", -1).takeIf { it > 0 }
    } catch (_: Throwable) {
        null
    }
}
