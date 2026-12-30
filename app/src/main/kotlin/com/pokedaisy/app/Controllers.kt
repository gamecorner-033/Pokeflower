package com.pokedaisy.app

import android.view.InputDevice
import android.view.KeyEvent

/** Game controllers attached to the device, for the touch controls' AUTO (the game's activity and Settings). */
object Controllers {
    /** A real controller: built-in handheld controls or a pad, never a phone's own keys / sensors. Some phones list a
     * built-in device with a joystick source (and no buttons), which used to hide AUTO's touch controls for good; a
     * gamepad source with an A button is what counts. */
    fun isGamepad(d: InputDevice) = !d.isVirtual &&
        d.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD &&
        d.hasKeys(KeyEvent.KEYCODE_BUTTON_A).firstOrNull() == true

    /** Whether any controller is attached now. */
    fun anyConnected(): Boolean = InputDevice.getDeviceIds().any { id -> InputDevice.getDevice(id)?.let(::isGamepad) == true }

    /** Display name of the active controller (prefers external USB/Bluetooth pads such as Xbox over built-in ones). */
    fun connectedName(): String? {
        val pads = ArrayList<InputDevice>()
        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            if (isGamepad(dev)) pads.add(dev)
        }
        if (pads.isEmpty()) return null
        val external = pads.firstOrNull { d ->
            val n = d.name.orEmpty().lowercase()
            "xbox" in n || "wireless" in n || "dualsense" in n || "dualshock" in n || "pro controller" in n || "8bitdo" in n || "gamesir" in n
        }
        return (external ?: pads.first()).name?.takeIf { it.isNotBlank() } ?: "Controller"
    }
}
