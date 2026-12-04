package com.pavan.kriya.actions

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.util.Log
import androidx.core.content.ContextCompat
import com.pavan.kriya.data.ContactMatch
import com.pavan.kriya.parser.RedialType

/**
 * Queries the device's local CallLog for smart redial ("call back", "last missed call", etc.).
 */
object CallHelper {

    private const val TAG = "Kriya"

    @SuppressLint("MissingPermission")
    fun getLastCall(context: Context, type: RedialType): ContactMatch? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "READ_CALL_LOG permission not granted")
            return null
        }

        val selection = when (type) {
            RedialType.LAST_MISSED -> "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE}"
            RedialType.LAST_INCOMING -> "${CallLog.Calls.TYPE} = ${CallLog.Calls.INCOMING_TYPE}"
            RedialType.LAST_CALL -> null
        }

        val projection = arrayOf(
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME
        )

        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                selection,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val number = cursor.getString(0)?.trim().orEmpty()
                    val name = cursor.getString(1)?.trim().orEmpty()
                    if (number.isNotEmpty()) {
                        val display = name.ifBlank { number }
                        Log.i(TAG, "CallLog resolved $type -> $display ($number)")
                        return ContactMatch(displayName = display, phoneNumber = number)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query CallLog: ${e.message}", e)
        }
        return null
    }
}
