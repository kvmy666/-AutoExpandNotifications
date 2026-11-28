package io.github.kvmy666.autoexpand.hook.notif.systemui

/** Result of executing one [io.github.kvmy666.autoexpand.hook.notif.core.CoreWrite]. */
enum class WriteStatus { APPLIED, SKIPPED, FAILED }

data class WriteOutcome(val status: WriteStatus, val reason: String = "") {
    companion object {
        fun applied(reason: String = "") = WriteOutcome(WriteStatus.APPLIED, reason)
        fun skipped(reason: String) = WriteOutcome(WriteStatus.SKIPPED, reason)
        fun failed(reason: String) = WriteOutcome(WriteStatus.FAILED, reason)
    }
}
