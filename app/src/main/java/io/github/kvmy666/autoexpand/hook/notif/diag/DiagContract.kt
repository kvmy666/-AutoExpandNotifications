package io.github.kvmy666.autoexpand.hook.notif.diag

import java.security.MessageDigest

/**
 * Frozen contract shared by the SystemUI-side dump and the app-side reader.
 *
 * The action is answered by a receiver installed inside SystemUI through `SafeHooks`; the
 * receiver is registered with [DIAG_PERMISSION], so only an app holding that signature permission
 * can ask for the dump. Keys never travel raw: [DiagKey] keeps the package and a short hash only.
 */
const val DIAG_SCHEMA = "ae-diag/1"
const val DIAG_ACTION = "io.github.kvmy666.autoexpand.action.DIAG_DUMP"
const val DIAG_PERMISSION = "io.github.kvmy666.autoexpand.permission.DIAG"

/** Hard cap for the ordered-broadcast result. The Builder trims decisions to stay under it. */
const val DIAG_MAX_CHARS = 200_000

/** One SBN key looks like `0|pkg|id|tag|uid`; only the package and a hash survive. */
object DiagKey {

    fun pkgOf(key: String): String {
        val parts = key.split('|')
        return if (parts.size >= 2 && parts[1].isNotBlank()) parts[1] else "unknown"
    }

    /** First 8 hex chars of SHA-256. Stable across processes and platforms. */
    fun hashOf(key: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(8)
        for (i in 0 until 4) {
            val b = bytes[i].toInt() and 0xff
            out.append(HEX[(b ushr 4) and 0x0f]).append(HEX[b and 0x0f])
        }
        return out.toString()
    }

    /** `pkg#hash` — the only key form allowed in a dump or a report. */
    fun redact(key: String): String = pkgOf(key) + "#" + hashOf(key)

    private const val HEX = "0123456789abcdef"
}
