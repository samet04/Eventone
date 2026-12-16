package com.example.equalizer.data

import android.media.AudioDeviceInfo
import android.media.AudioManager

/**
 * A stored set of settings for an output device or an app. [key] identifies it; [name] is the
 * product name of Bluetooth and USB devices, the package name of apps, and empty otherwise. The
 * visible label is resolved in the UI, so that it follows the app language.
 */
data class Profile(val key: String, val name: String) {
    val kind: Kind
        get() = when {
            key.startsWith(APP_PREFIX) -> Kind.APP
            key.startsWith(BLUETOOTH_PREFIX) -> Kind.BLUETOOTH
            key.startsWith(USB_PREFIX) -> Kind.USB
            key == WIRED_KEY -> Kind.WIRED
            else -> Kind.SPEAKER
        }

    /** Device kinds are ordered by routing priority; APP is not a device. */
    enum class Kind { BLUETOOTH, USB, WIRED, SPEAKER, APP }

    companion object {
        internal const val APP_PREFIX = "app:"
        internal const val BLUETOOTH_PREFIX = "bt:"
        internal const val USB_PREFIX = "usb:"
        internal const val WIRED_KEY = "wired"
        internal const val SPEAKER_KEY = "speaker"

        fun forApp(packageName: String) = Profile(APP_PREFIX + packageName, packageName)
    }
}

/**
 * Android routes media to the most recently connected external device, which in practice follows
 * this priority. The exact route is only exposed through system APIs.
 */
internal object OutputDevices {
    private fun kind(type: Int): Profile.Kind? = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_HEARING_AID,
        -> Profile.Kind.BLUETOOTH

        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        -> Profile.Kind.USB

        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        -> Profile.Kind.WIRED

        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Profile.Kind.SPEAKER
        else -> null
    }

    fun current(audioManager: AudioManager): Profile {
        val best = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .mapNotNull { device -> kind(device.type)?.let { device to it } }
            .minByOrNull { it.second.ordinal }
        val name = best?.first?.productName?.toString()?.trim().orEmpty()
        return when (best?.second ?: Profile.Kind.SPEAKER) {
            Profile.Kind.BLUETOOTH -> Profile(Profile.BLUETOOTH_PREFIX + name, name)
            Profile.Kind.USB -> Profile(Profile.USB_PREFIX + name, name)
            Profile.Kind.WIRED -> Profile(Profile.WIRED_KEY, "")
            else -> Profile(Profile.SPEAKER_KEY, "")
        }
    }
}
