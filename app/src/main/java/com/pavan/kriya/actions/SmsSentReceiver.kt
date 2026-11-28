package com.pavan.kriya.actions

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.util.Log
import android.widget.Toast

/**
 * Receives the PendingIntent broadcast from SmsManager.sendMultipartTextMessage
 * and notifies the user whether the SMS was sent or failed (with fallback to ACTION_SENDTO).
 */
class SmsSentReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val phoneNumber = intent.getStringExtra(EXTRA_PHONE_NUMBER).orEmpty()
        val message = intent.getStringExtra(EXTRA_MESSAGE).orEmpty()

        when (resultCode) {
            Activity.RESULT_OK -> {
                Log.i(TAG, "SMS sent successfully to $phoneNumber")
                Toast.makeText(context, "Sent ✅", Toast.LENGTH_SHORT).show()
            }

            else -> {
                val reason = when (resultCode) {
                    SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "Generic failure"
                    SmsManager.RESULT_ERROR_NO_SERVICE -> "No cellular service"
                    SmsManager.RESULT_ERROR_NULL_PDU -> "Null PDU"
                    SmsManager.RESULT_ERROR_RADIO_OFF -> "Airplane mode / radio off"
                    else -> "Error code $resultCode"
                }
                Log.e(TAG, "SMS failed to $phoneNumber: $reason")
                Toast.makeText(context, "SMS failed: $reason", Toast.LENGTH_LONG).show()

                if (phoneNumber.isNotEmpty()) {
                    IntentActions.openSmsComposerFallback(context, phoneNumber, message)
                }
            }
        }
    }

    companion object {
        private const val TAG = "Kriya"
        const val ACTION_SMS_SENT = "com.pavan.kriya.ACTION_SMS_SENT"
        const val EXTRA_PHONE_NUMBER = "extra_phone_number"
        const val EXTRA_MESSAGE = "extra_message"
    }
}
