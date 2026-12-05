package com.pavan.kriya.voice

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

sealed class HeadsetSource {
    data class Wired(val device: AudioDeviceInfo) : HeadsetSource()
    data class Bluetooth(val device: AudioDeviceInfo, val name: String) : HeadsetSource()
    data object None : HeadsetSource()

    fun displayLabel(): String = when (this) {
        is Wired -> "Wired"
        is Bluetooth -> "Bluetooth: $name"
        is None -> "No headset"
    }
}

/**
 * Picks the active external microphone (Wired/USB first, then Bluetooth SCO/BLE)
 * and routes communication audio to it. Never uses the broken built-in mic.
 */
object HeadsetAudioHelper {

    private const val TAG = "Kriya"

    fun getActiveSource(context: Context): HeadsetSource {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return HeadsetSource.None
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)

        val wired = inputs.firstOrNull { isWiredHeadsetDevice(it) }
        if (wired != null) {
            return HeadsetSource.Wired(wired)
        }

        val bt = inputs.firstOrNull { isBluetoothHeadsetDevice(it) }
        if (bt != null) {
            val name = bt.productName?.toString()?.trim().orEmpty().ifBlank { "Headset" }
            return HeadsetSource.Bluetooth(bt, name)
        }

        return HeadsetSource.None
    }

    fun getActiveSourceLabel(context: Context): String {
        return getActiveSource(context).displayLabel()
    }

    fun hasAnyHeadsetMic(context: Context): Boolean = getActiveSource(context) !is HeadsetSource.None

    fun hasWiredHeadsetMic(context: Context): Boolean = getActiveSource(context) is HeadsetSource.Wired

    fun preferHeadsetMic(context: Context): HeadsetSource {
        val source = getActiveSource(context)
        Log.d(TAG, "Audio source selected: ${source.displayLabel()}")
        if (source is HeadsetSource.None) return source

        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return source
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val commDevices = am.availableCommunicationDevices
            val target = when (source) {
                is HeadsetSource.Wired -> commDevices.firstOrNull { isWiredHeadsetDevice(it) }
                is HeadsetSource.Bluetooth -> commDevices.firstOrNull { isBluetoothHeadsetDevice(it) }
                is HeadsetSource.None -> null
            }
            if (target != null) {
                val ok = am.setCommunicationDevice(target)
                Log.d(TAG, "setCommunicationDevice(${target.productName}, type=${target.type}) -> $ok")
            }
        } else if (source is HeadsetSource.Bluetooth) {
            @Suppress("DEPRECATION")
            runCatching { am.startBluetoothSco() }
        }
        return source
    }

    fun clearPreferredMic(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { am.clearCommunicationDevice() }
        }
        @Suppress("DEPRECATION")
        if (am.isBluetoothScoOn) {
            runCatching { am.stopBluetoothSco() }
        }
    }

    fun registerHeadsetCallback(
        context: Context,
        onChanged: (HeadsetSource) -> Unit
    ): AudioDeviceCallback? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                onChanged(getActiveSource(context))
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                onChanged(getActiveSource(context))
            }
        }
        am.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        return callback
    }

    fun unregisterHeadsetCallback(context: Context, callback: AudioDeviceCallback?) {
        if (callback == null) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching { am.unregisterAudioDeviceCallback(callback) }
    }

    private fun isWiredHeadsetDevice(device: AudioDeviceInfo): Boolean {
        return device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            device.type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    private fun isBluetoothHeadsetDevice(device: AudioDeviceInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                device.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        } else {
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
    }
}
