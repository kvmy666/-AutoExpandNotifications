package io.github.kvmy666.autoexpand

sealed class ZoneAction {
    object NoAction           : ZoneAction()
    object ToggleFlashlight   : ZoneAction()
    object TogglePowerSaver   : ZoneAction()
    object ToggleWifi         : ZoneAction()
    object ToggleBluetooth    : ZoneAction()
    object ToggleMobileData   : ZoneAction()
    object ToggleDnd          : ZoneAction()
    object ToggleAutoRotate   : ZoneAction()
    object ToggleAirplaneMode : ZoneAction()
    data class OpenApp(val packageName: String) : ZoneAction()
    object OpenSnapperHistory : ZoneAction()
    object OpenRecents        : ZoneAction()
    object OpenCamera         : ZoneAction()
    object TakeScreenshot     : ZoneAction()
    object LockScreen         : ZoneAction()
    object VolumeUp           : ZoneAction()
    object VolumeDown         : ZoneAction()
    object VolumeMute         : ZoneAction()
    object ShowNotifications  : ZoneAction()
    object ShowQuickSettings  : ZoneAction()
    object RingerNormal       : ZoneAction()
    object RingerVibrate      : ZoneAction()
    object RingerSilent       : ZoneAction()
    object CycleRinger        : ZoneAction()
    object MediaPlayPause     : ZoneAction()
    object MediaNext          : ZoneAction()
    object MediaPrev          : ZoneAction()
    object BrightnessUp       : ZoneAction()
    object BrightnessDown     : ZoneAction()
    data class LaunchShortcut(val packageName: String, val shortcutId: String, val label: String = "") : ZoneAction()

    fun toKey(): String = when (this) {
        is NoAction           -> "no_action"
        is ToggleFlashlight   -> "toggle_flashlight"
        is TogglePowerSaver   -> "toggle_power_saver"
        is ToggleWifi         -> "toggle_wifi"
        is ToggleBluetooth    -> "toggle_bluetooth"
        is ToggleMobileData   -> "toggle_mobile_data"
        is ToggleDnd          -> "toggle_dnd"
        is ToggleAutoRotate   -> "toggle_auto_rotate"
        is ToggleAirplaneMode -> "toggle_airplane_mode"
        is OpenApp            -> "open_app"
        is OpenSnapperHistory -> "open_snapper_history"
        is OpenRecents        -> "open_recents"
        is OpenCamera         -> "open_camera"
        is TakeScreenshot     -> "take_screenshot"
        is LockScreen         -> "lock_screen"
        is VolumeUp           -> "volume_up"
        is VolumeDown         -> "volume_down"
        is VolumeMute         -> "volume_mute"
        is ShowNotifications  -> "show_notifications"
        is ShowQuickSettings  -> "show_quick_settings"
        is RingerNormal       -> "ringer_normal"
        is RingerVibrate      -> "ringer_vibrate"
        is RingerSilent       -> "ringer_silent"
        is CycleRinger        -> "cycle_ringer"
        is MediaPlayPause     -> "media_play_pause"
        is MediaNext          -> "media_next"
        is MediaPrev          -> "media_prev"
        is BrightnessUp       -> "brightness_up"
        is BrightnessDown     -> "brightness_down"
        is LaunchShortcut     -> "launch_shortcut"
    }

    companion object {
        fun fromKey(key: String, pkg: String = "", shortcutData: String = ""): ZoneAction = when (key) {
            "toggle_flashlight"    -> ToggleFlashlight
            "toggle_power_saver"   -> TogglePowerSaver
            "toggle_wifi"          -> ToggleWifi
            "toggle_bluetooth"     -> ToggleBluetooth
            "toggle_mobile_data"   -> ToggleMobileData
            "toggle_dnd"           -> ToggleDnd
            "toggle_auto_rotate"   -> ToggleAutoRotate
            "toggle_airplane_mode" -> ToggleAirplaneMode
            "open_app"             -> OpenApp(pkg)
            "open_snapper_history" -> OpenSnapperHistory
            "open_recents"         -> OpenRecents
            "open_camera"          -> OpenCamera
            "take_screenshot"      -> TakeScreenshot
            "lock_screen"          -> LockScreen
            "volume_up"            -> VolumeUp
            "volume_down"          -> VolumeDown
            "volume_mute"          -> VolumeMute
            "show_notifications"   -> ShowNotifications
            "show_quick_settings"  -> ShowQuickSettings
            "ringer_normal"        -> RingerNormal
            "ringer_vibrate"       -> RingerVibrate
            "ringer_silent"        -> RingerSilent
            "cycle_ringer"         -> CycleRinger
            "media_play_pause"     -> MediaPlayPause
            "media_next"           -> MediaNext
            "media_prev"           -> MediaPrev
            "brightness_up"        -> BrightnessUp
            "brightness_down"      -> BrightnessDown
            "launch_shortcut"      -> {
                // Format: "pkg::id" (legacy) or "pkg::id::label"
                val parts = shortcutData.split("::", limit = 3)
                if (parts.size >= 2 && parts[0].isNotBlank() && parts[1].isNotBlank())
                    LaunchShortcut(parts[0], parts[1], parts.getOrElse(2) { "" })
                else NoAction
            }
            else                   -> NoAction
        }

        // Ordered list for UI display: key → display name.
        // "launch_shortcut" appears twice for discoverability: top of list and near other "open" actions.
        val ALL: List<Pair<String, String>> = listOf(
            "no_action"            to "No action",
            "launch_shortcut"      to "Anywhere shortcut",
            "toggle_flashlight"    to "Flashlight on or off",
            "toggle_wifi"          to "Wi-Fi on or off",
            "toggle_bluetooth"     to "Bluetooth on or off",
            "toggle_mobile_data"   to "Mobile data on or off",
            "toggle_airplane_mode" to "Airplane mode on or off",
            "toggle_dnd"           to "Do Not Disturb on or off",
            "toggle_auto_rotate"   to "Auto rotate on or off",
            "toggle_power_saver"   to "Power saver on or off",
            "open_app"             to "Open an app",
            "open_snapper_history" to "Open saved screenshots",
            "launch_shortcut"      to "Anywhere shortcut",
            "open_camera"          to "Open camera",
            "open_recents"         to "Open recent apps",
            "take_screenshot"      to "Take a screenshot",
            "lock_screen"          to "Lock the screen",
            "volume_up"            to "Volume up",
            "volume_down"          to "Volume down",
            "volume_mute"          to "Mute or unmute",
            "show_notifications"   to "Open notifications",
            "show_quick_settings"  to "Open quick settings",
            "media_play_pause"     to "Play or pause",
            "media_next"           to "Next track",
            "media_prev"           to "Previous track",
            "brightness_up"        to "Brighter",
            "brightness_down"      to "Dimmer",
            "ringer_normal"        to "Ringer: normal",
            "ringer_vibrate"       to "Ringer: vibrate",
            "ringer_silent"        to "Ringer: silent",
            "cycle_ringer"         to "Change ringer mode",
        )
    }
}
