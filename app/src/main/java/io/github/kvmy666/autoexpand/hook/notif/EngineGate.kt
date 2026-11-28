package io.github.kvmy666.autoexpand.hook.notif

/**
 * Publish point between install and the first notification hook body.
 *
 * [NotifHooks.install] clears this before it touches SystemUI classes and sets it only after the
 * whole engine (bind + aux hooks + row hooks) is installed. Every notification hook body passes
 * `enabled = { EngineGate.ready }` to `SafeHooks.run`, so no body can run against a half-installed
 * engine. A failed install leaves it `false`.
 */
object EngineGate {
    @Volatile var ready = false
}
