package com.pavan.kriya.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.ContextCompat

data class SimInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val carrierName: String,
    val phoneNumber: String
) {
    val slotNumber: Int get() = slotIndex + 1

    fun label(): String {
        val carrier = carrierName.ifBlank { "Carrier" }
        return if (phoneNumber.isNotBlank()) {
            "SIM $slotNumber • $carrier ($phoneNumber)"
        } else {
            "SIM $slotNumber • $carrier"
        }
    }
}

/**
 * Discovers active SIMs via SubscriptionManager and persists the user's preferred default SMS SIM.
 */
object SimHelper {

    private const val TAG = "Kriya"
    private const val PREFS_NAME = "kriya_sim_prefs"
    private const val KEY_DEFAULT_SMS_SUB_ID = "default_sms_sub_id"
    private const val KEY_DEFAULT_CALL_SUB_ID = "default_call_sub_id"

    @SuppressLint("MissingPermission")
    fun getActiveSims(context: Context): List<SimInfo> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.d(TAG, "READ_PHONE_STATE not granted; cannot list active SIMs")
            return emptyList()
        }

        val subManager = context.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        val infos: List<SubscriptionInfo> = try {
            subManager.activeSubscriptionInfoList.orEmpty()
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException reading activeSubscriptionInfoList: ${e.message}")
            return emptyList()
        }

        val sims = infos.sortedBy { it.simSlotIndex }.map { info ->
            val number = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    subManager.getPhoneNumber(info.subscriptionId).orEmpty()
                } catch (_: SecurityException) {
                    ""
                }
            } else {
                @Suppress("DEPRECATION")
                info.number.orEmpty()
            }

            SimInfo(
                subscriptionId = info.subscriptionId,
                slotIndex = info.simSlotIndex,
                carrierName = info.carrierName?.toString()?.trim().orEmpty(),
                phoneNumber = number.trim()
            )
        }

        Log.d(TAG, "Active SIMs (${sims.size}): ${sims.joinToString { it.label() }}")
        return sims
    }

    fun getSavedDefaultSimId(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_DEFAULT_SMS_SUB_ID, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
    }

    fun setSavedDefaultSimId(context: Context, subscriptionId: Int) {
        Log.i(TAG, "Saving default SMS subscriptionId=$subscriptionId")
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_DEFAULT_SMS_SUB_ID, subscriptionId)
            .apply()
    }

    fun getSavedDefaultCallSimId(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_DEFAULT_CALL_SUB_ID, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
    }

    fun setSavedDefaultCallSimId(context: Context, subscriptionId: Int) {
        Log.i(TAG, "Saving default Call subscriptionId=$subscriptionId")
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_DEFAULT_CALL_SUB_ID, subscriptionId)
            .apply()
    }

    fun getEffectiveDefaultCallSubId(context: Context): Int {
        val saved = getSavedDefaultCallSimId(context)
        if (saved != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            val active = getActiveSims(context)
            if (active.isEmpty() || active.any { it.subscriptionId == saved }) {
                return saved
            }
        }
        return SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    /**
     * Returns the user's saved default SIM if still active, otherwise the system's default SMS subId.
     */
    fun getEffectiveDefaultSmsSubId(context: Context): Int {
        val saved = getSavedDefaultSimId(context)
        if (saved != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            val active = getActiveSims(context)
            if (active.isEmpty() || active.any { it.subscriptionId == saved }) {
                return saved
            }
        }
        return SubscriptionManager.getDefaultSmsSubscriptionId()
    }

    fun resolveSimQuery(context: Context, query: String): SimInfo? {
        val normalized = query.trim().lowercase()
        if (normalized.isEmpty()) return null

        val sims = getActiveSims(context)
        if (sims.isEmpty()) return null

        // Match "sim 1", "sim1", "1", "sim 2", "sim2", "2"
        val slotMatch = Regex("""^(?:sim\s*)?(\d+)$""").matchEntire(normalized)
        if (slotMatch != null) {
            val slotNum = slotMatch.groupValues[1].toIntOrNull()
            if (slotNum != null) {
                return sims.firstOrNull { it.slotNumber == slotNum }
            }
        }

        // Match by carrier name (exact then contains)
        return sims.firstOrNull { it.carrierName.equals(normalized, ignoreCase = true) }
            ?: sims.firstOrNull { it.carrierName.lowercase().contains(normalized) }
    }
}
