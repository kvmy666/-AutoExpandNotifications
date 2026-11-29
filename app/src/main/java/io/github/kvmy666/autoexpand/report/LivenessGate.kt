package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot

/** The pid/startedAt pair carried by the SystemUI hook-ready broadcast. */
data class HookSignal(val pid: Int, val startedAtMs: Long)

enum class LivenessState {
    /** A parsed dump from the current, fully-ready SystemUI process. */
    LIVE,

    /** No broadcast answer at all. */
    NO_ANSWER,

    /** The dump cannot identify its process. */
    NO_PROCESS,

    /** A dump exists, but it belongs to a different SystemUI process than the hook signal. */
    PROCESS_CHANGED,
}

data class LivenessResult(val state: LivenessState, val detail: String = "") {
    val live: Boolean get() = state == LivenessState.LIVE
}

/**
 * The one send gate for automatic reports.
 *
 * Pure: no Android, no clock, no I/O. A pulse may send only when the live diag answer comes from
 * the same SystemUI process that emitted the hook-ready signal and identifies that process.
 * `engineReady`/`runtimeReady` stay in the detail and are diagnosed like any other fault: requiring
 * them true would silence the exact "engine not installed" error the report exists to carry.
 * `dump-unavailable` is therefore never a trigger for an automatic send; the manual report keeps
 * it for the user.
 */
object LivenessGate {

    fun evaluate(
        snapshot: DiagSnapshot?,
        dumpError: String?,
        signal: HookSignal?,
    ): LivenessResult {
        if (snapshot == null) {
            return LivenessResult(LivenessState.NO_ANSWER, "reason=${dumpError ?: "empty"}")
        }
        val pid = snapshot.build.pid
        val startedAt = snapshot.build.startedAtMs
        if (pid <= 0 || startedAt <= 0L) {
            return LivenessResult(LivenessState.NO_PROCESS, "pid=$pid startedAt=$startedAt")
        }
        if (signal != null && (signal.pid != pid || signal.startedAtMs != startedAt)) {
            return LivenessResult(
                LivenessState.PROCESS_CHANGED,
                "signal=${signal.pid}/${signal.startedAtMs} dump=$pid/$startedAt",
            )
        }
        val runtime = snapshot.runtime
        return LivenessResult(
            LivenessState.LIVE,
            "pid=$pid startedAt=$startedAt engineReady=${runtime.engineReady} " +
                "runtimeReady=${runtime.runtimeReady}",
        )
    }
}
