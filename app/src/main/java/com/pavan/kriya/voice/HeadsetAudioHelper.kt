package com.pavan.kriya.voice

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Detects wired/USB headset microphones (since built-in mic is broken) and routes
 * communication audio input to the headset mic when available.
 */
object HeadsetAudioHelper {

    private const val TAG = "Kriya"

    fun hasWiredHeadsetMic(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        return inputs.any { isWiredHeadsetDevice(it) }
    }

    fun preferHeadsetMic(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val commDevice = am.availableCommunicationDevices.firstOrNull { isWiredHeadsetDevice(it) }
        if (commDevice != null) {
            val ok = am.setCommunicationDevice(commDevice)
            Log.d(TAG, "setCommunicationDevice(${commDevice.productName}, type=${commDevice.type}) -> $ok")
        }
    }

    fun clearPreferredMic(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching { am.clearCommunicationDevice() }
    }

    fun registerHeadsetCallback(
        context: Context,
        onChanged: (hasHeadset: Boolean) -> Unit
    ): AudioDeviceCallback? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                onChanged(hasWiredHeadsetMic(context))
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                onChanged(hasWiredHeadsetMic(context))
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
}
