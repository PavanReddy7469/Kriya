package com.pavan.kriya.actions

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.util.Log
import com.pavan.kriya.agent.TaskPlanner
import com.pavan.kriya.data.AppResolver
import com.pavan.kriya.data.ContactMatch
import com.pavan.kriya.data.ContactResolver
import com.pavan.kriya.data.PermissionHelper
import com.pavan.kriya.data.SettingsStore
import com.pavan.kriya.data.SimHelper
import com.pavan.kriya.messages.MessageMemoryStore
import com.pavan.kriya.safety.KriyaPauseManager
import com.pavan.kriya.safety.PauseResumeOutcome
import com.pavan.kriya.safety.SafetyGuardrails
import com.pavan.kriya.voice.HeadsetAudioHelper
import com.pavan.kriya.parser.CallControlAction
import com.pavan.kriya.parser.CommandParser
import com.pavan.kriya.parser.ConversationContext
import com.pavan.kriya.parser.ParsedCommand
import com.pavan.kriya.parser.VolumeAction

/**
 * Represents a sensitive action (calls, SMS, WhatsApp) awaiting explicit user confirmation.
 */
data class PendingConfirmation(
    val summary: String,
    val execute: () -> ActionResult
)

data class SimChoice(
    val label: String,
    val execute: () -> ActionResult
)

data class ChoiceOption(
    val label: String,
    val nextOutcome: () -> ExecutionOutcome
)

sealed class ExecutionOutcome {
    data class Executed(val result: ActionResult) : ExecutionOutcome()
    data class NeedsConfirmation(val pending: PendingConfirmation) : ExecutionOutcome()
    data class NeedsSimChoice(
        val summary: String,
        val options: List<SimChoice>
    ) : ExecutionOutcome()
    data class NeedsChoice(
        val summary: String,
        val options: List<ChoiceOption>
    ) : ExecutionOutcome()
    data class AsyncTask(
        val initialMessage: String,
        val run: suspend () -> ActionResult
    ) : ExecutionOutcome()
}

/**
 * Coordinates command parsing, contact/app resolution, confirmation gating, and execution.
 */
class ActionExecutor(private val context: Context) {

    private val contactResolver = ContactResolver(context)
    private val appResolver = AppResolver(context)

    fun handleCommand(rawInput: String): ExecutionOutcome {
        val resolvedInput = ConversationContext.resolveFollowUp(rawInput)
        val cmd = CommandParser.parse(resolvedInput) { appQuery ->
            appResolver.resolve(appQuery) != null
        }
        ConversationContext.update(resolvedInput, cmd)
        return when (cmd) {
            is ParsedCommand.SetAlarm -> {
                ExecutionOutcome.Executed(
                    IntentActions.setAlarm(context, cmd.hour, cmd.minute, cmd.label)
                )
            }

            is ParsedCommand.OpenApp -> {
                val app = appResolver.resolve(cmd.appQuery)
                if (app == null) {
                    ExecutionOutcome.Executed(
                        ActionResult.Failure("App not found: \"${cmd.appQuery}\"")
                    )
                } else {
                    ExecutionOutcome.Executed(
                        IntentActions.openApp(context, app.label, app.packageName)
                    )
                }
            }

            is ParsedCommand.CallControl -> {
                val res = IntentActions.performCallControl(context, cmd.action)
                val finalRes = if (res is ActionResult.Failure &&
                    (cmd.action == CallControlAction.MUTE || cmd.action == CallControlAction.UNMUTE)
                ) {
                    PhoneControlActions.controlVolume(
                        context,
                        if (cmd.action == CallControlAction.MUTE) VolumeAction.MUTE else VolumeAction.UNMUTE,
                        null
                    )
                } else {
                    res
                }
                ExecutionOutcome.Executed(finalRes)
            }

            is ParsedCommand.Flashlight -> {
                ExecutionOutcome.Executed(PhoneControlActions.setFlashlight(context, cmd.on))
            }

            is ParsedCommand.Volume -> {
                ExecutionOutcome.Executed(PhoneControlActions.controlVolume(context, cmd.action, cmd.percent))
            }

            is ParsedCommand.Ringer -> {
                ExecutionOutcome.Executed(PhoneControlActions.setRingerMode(context, cmd.mode))
            }

            is ParsedCommand.Brightness -> {
                ExecutionOutcome.Executed(PhoneControlActions.controlBrightness(context, cmd.action, cmd.percent))
            }

            is ParsedCommand.DoNotDisturb -> {
                ExecutionOutcome.Executed(PhoneControlActions.setDoNotDisturb(context, cmd.on))
            }

            is ParsedCommand.RotationLock -> {
                ExecutionOutcome.Executed(PhoneControlActions.setRotationLock(context, cmd.locked))
            }

            is ParsedCommand.ScreenTimeout -> {
                ExecutionOutcome.Executed(PhoneControlActions.setScreenTimeout(context, cmd.seconds))
            }

            is ParsedCommand.StatusQuery -> {
                ExecutionOutcome.Executed(PhoneControlActions.answerStatusQuery(context, cmd.type))
            }

            is ParsedCommand.PanelToggle -> {
                if (SettingsStore.isKriyaPaused(context)) {
                    return ExecutionOutcome.Executed(
                        ActionResult.Failure("Kriya is paused. Say resume Kriya")
                    )
                }
                val label = cmd.target.name.lowercase().replace('_', ' ')
                ExecutionOutcome.AsyncTask(
                    initialMessage = "Toggling $label ${if (cmd.on) "on" else "off"}…"
                ) {
                    PhoneControlActions.togglePanelAndVerify(context, cmd.target, cmd.on)
                }
            }

            is ParsedCommand.DarkMode -> {
                if (SettingsStore.isKriyaPaused(context)) {
                    return ExecutionOutcome.Executed(
                        ActionResult.Failure("Kriya is paused. Say resume Kriya")
                    )
                }
                ExecutionOutcome.AsyncTask(
                    initialMessage = "Switching dark mode ${if (cmd.on) "on" else "off"}…"
                ) {
                    PhoneControlActions.toggleDarkModeFallback(context, cmd.on)
                }
            }

            is ParsedCommand.PauseKriya -> {
                val res = KriyaPauseManager.pause(context)
                ExecutionOutcome.Executed(
                    when (res) {
                        is PauseResumeOutcome.Success -> ActionResult.Success(res.message)
                        is PauseResumeOutcome.NeedsPermission -> ActionResult.Failure(res.message)
                    }
                )
            }

            is ParsedCommand.ResumeKriya -> {
                val res = KriyaPauseManager.resume(context)
                ExecutionOutcome.Executed(
                    when (res) {
                        is PauseResumeOutcome.Success -> ActionResult.Success(res.message)
                        is PauseResumeOutcome.NeedsPermission -> ActionResult.Failure(res.message)
                    }
                )
            }

            is ParsedCommand.ReadMessages -> {
                ExecutionOutcome.Executed(handleReadMessages(cmd.senderQuery))
            }

            is ParsedCommand.WhoMessaged -> {
                ExecutionOutcome.Executed(handleWhoMessaged())
            }

            is ParsedCommand.ClearMessageMemory -> {
                MessageMemoryStore.clear()
                ExecutionOutcome.Executed(ActionResult.Success("Message memory cleared"))
            }

            is ParsedCommand.MarkMessagesRead -> {
                val count = MessageMemoryStore.markAllAsRead(context)
                ExecutionOutcome.Executed(ActionResult.Success("Marked $count message(s) as read"))
            }

            is ParsedCommand.ReplyMessage -> {
                handleReplyMessage(cmd.senderQuery, cmd.replyText)
            }

            is ParsedCommand.SummarizeMessages -> {
                val preCheck = checkMessageAccessAndHeadset()
                if (preCheck != null) {
                    ExecutionOutcome.Executed(preCheck)
                } else {
                    val msgs = MessageMemoryStore.getAll()
                    if (msgs.isEmpty()) {
                        ExecutionOutcome.Executed(ActionResult.Success("No new messages to summarize"))
                    } else {
                        ExecutionOutcome.AsyncTask("This may take a few seconds") {
                            TaskPlanner(context).summarizeMessages(msgs).fold(
                                onSuccess = { ActionResult.Success(it) },
                                onFailure = { ActionResult.Failure(it.localizedMessage ?: "Summarization failed") }
                            )
                        }
                    }
                }
            }

            is ParsedCommand.Redial -> {
                val last = CallHelper.getLastCall(context, cmd.type)
                if (last == null) {
                    ExecutionOutcome.Executed(
                        ActionResult.Failure("No recent call found (check Call Log permission)")
                    )
                } else {
                    prepareCallWithSimAndConfirm(last, simQuery = null)
                }
            }

            is ParsedCommand.CallContact -> {
                SafetyGuardrails.canPlaceCall(context)?.let { limitMsg ->
                    return ExecutionOutcome.Executed(ActionResult.Failure(limitMsg))
                }
                Log.d("Kriya", "Handling CallContact query=\"${cmd.contactQuery}\", sim=${cmd.simQuery}")
                val matches = contactResolver.resolveAll(cmd.contactQuery)
                when {
                    matches.isEmpty() -> {
                        val topContacts = contactResolver.getTopContacts(6)
                        if (topContacts.isEmpty()) {
                            ExecutionOutcome.Executed(
                                ActionResult.Failure("Contact not found: \"${cmd.contactQuery}\"")
                            )
                        } else {
                            Log.i("Kriya", "Unknown contact \"${cmd.contactQuery}\"; asking Who is X?")
                            ExecutionOutcome.NeedsChoice(
                                summary = "Who is ${cmd.contactQuery}? Pick a contact to save as alias:",
                                options = topContacts.map { c ->
                                    ChoiceOption("${c.displayName} (${c.phoneNumber})") {
                                        contactResolver.setAlias(
                                            cmd.contactQuery,
                                            c.displayName,
                                            c.phoneNumber
                                        )
                                        prepareCallWithSimAndConfirm(c, cmd.simQuery)
                                    }
                                }
                            )
                        }
                    }

                    matches.size > 1 -> {
                        Log.i("Kriya", "Multiple matches (${matches.size}) for \"${cmd.contactQuery}\"")
                        ExecutionOutcome.NeedsChoice(
                            summary = "Multiple contacts match \"${cmd.contactQuery}\". Which one?",
                            options = matches.take(5).map { c ->
                                ChoiceOption("${c.displayName} (${c.phoneNumber})") {
                                    prepareCallWithSimAndConfirm(c, cmd.simQuery)
                                }
                            }
                        )
                    }

                    else -> {
                        prepareCallWithSimAndConfirm(matches.first(), cmd.simQuery)
                    }
                }
            }

            is ParsedCommand.SendSms -> {
                SafetyGuardrails.canSendMessage(context)?.let { limitMsg ->
                    return ExecutionOutcome.Executed(ActionResult.Failure(limitMsg))
                }
                Log.d("Kriya", "Handling SendSms for query=\"${cmd.contactQuery}\", simQuery=${cmd.simQuery}")
                val contact = contactResolver.resolve(cmd.contactQuery)
                if (contact == null) {
                    Log.w("Kriya", "Contact not found for SMS: \"${cmd.contactQuery}\"")
                    ExecutionOutcome.Executed(
                        ActionResult.Failure("Contact not found: \"${cmd.contactQuery}\"")
                    )
                } else {
                    var finalMessage = cmd.message
                    var explicitSubId: Int? = null
                    var simLabel: String? = null

                    if (!cmd.simQuery.isNullOrBlank()) {
                        val matchedSim = SimHelper.resolveSimQuery(context, cmd.simQuery)
                        if (matchedSim != null) {
                            explicitSubId = matchedSim.subscriptionId
                            simLabel = matchedSim.label()
                            Log.d("Kriya", "Resolved simQuery=\"${cmd.simQuery}\" -> $simLabel")
                        } else if (cmd.simQuery.lowercase().startsWith("sim") ||
                            cmd.simQuery.all { it.isDigit() }
                        ) {
                            Log.w("Kriya", "Requested SIM not found: ${cmd.simQuery}")
                            return ExecutionOutcome.Executed(
                                ActionResult.Failure("SIM not found: \"${cmd.simQuery}\"")
                            )
                        } else {
                            // Not a SIM or carrier name; keep "from <word>" inside the SMS text
                            finalMessage = "${cmd.message} from ${cmd.simQuery}"
                            Log.d("Kriya", "Treating \"from ${cmd.simQuery}\" as part of message text")
                        }
                    }

                    if (explicitSubId != null) {
                        ExecutionOutcome.NeedsConfirmation(
                            PendingConfirmation(
                                summary = "Send SMS to ${contact.displayName} (${contact.phoneNumber}) via $simLabel: \"$finalMessage\"?",
                                execute = {
                                    IntentActions.sendSms(
                                        context,
                                        contact.displayName,
                                        contact.phoneNumber,
                                        finalMessage,
                                        subscriptionId = explicitSubId
                                    )
                                }
                            )
                        )
                    } else {
                        val defaultSubId = SimHelper.getEffectiveDefaultSmsSubId(context)
                        val activeSims = SimHelper.getActiveSims(context)
                        if (defaultSubId == SubscriptionManager.INVALID_SUBSCRIPTION_ID &&
                            activeSims.size >= 2
                        ) {
                            Log.d("Kriya", "No default SMS SIM set and ${activeSims.size} SIMs active; asking user to pick")
                            ExecutionOutcome.NeedsSimChoice(
                                summary = "Pick SIM to send SMS to ${contact.displayName} (${contact.phoneNumber}): \"$finalMessage\"",
                                options = activeSims.map { sim ->
                                    SimChoice(
                                        label = sim.label(),
                                        execute = {
                                            IntentActions.sendSms(
                                                context,
                                                contact.displayName,
                                                contact.phoneNumber,
                                                finalMessage,
                                                subscriptionId = sim.subscriptionId
                                            )
                                        }
                                    )
                                }
                            )
                        } else {
                            ExecutionOutcome.NeedsConfirmation(
                                PendingConfirmation(
                                    summary = "Send SMS to ${contact.displayName} (${contact.phoneNumber}): \"$finalMessage\"?",
                                    execute = {
                                        val res = IntentActions.sendSms(
                                            context,
                                            contact.displayName,
                                            contact.phoneNumber,
                                            finalMessage
                                        )
                                        if (res is ActionResult.Success) SafetyGuardrails.recordMessageSent()
                                        res
                                    }
                                )
                            )
                        }
                    }
                }
            }

            is ParsedCommand.SendWhatsApp -> {
                SafetyGuardrails.canSendMessage(context)?.let { limitMsg ->
                    return ExecutionOutcome.Executed(ActionResult.Failure(limitMsg))
                }
                val contact = contactResolver.resolve(cmd.contactQuery)
                if (contact == null) {
                    ExecutionOutcome.Executed(
                        ActionResult.Failure("Contact not found: \"${cmd.contactQuery}\"")
                    )
                } else {
                    val appTag = if (cmd.useBusiness) "WhatsApp Business" else "WhatsApp"
                    ExecutionOutcome.NeedsConfirmation(
                        PendingConfirmation(
                            summary = "Send $appTag to ${contact.displayName} (${contact.phoneNumber}): \"${cmd.message}\"?",
                            execute = {
                                val res = IntentActions.openWhatsAppChat(
                                    context,
                                    contact.displayName,
                                    contact.phoneNumber,
                                    cmd.message,
                                    autoTapSend = true,
                                    useBusiness = cmd.useBusiness
                                )
                                if (res is ActionResult.Success) SafetyGuardrails.recordMessageSent()
                                res
                            }
                        )
                    )
                }
            }

            is ParsedCommand.Unknown -> {
                ExecutionOutcome.Executed(
                    ActionResult.Failure(
                        "Didn't understand \"${cmd.rawText}\". Try: \"set alarm 6am\", \"call amma\", \"open YouTube\", \"WhatsApp Ravi hi\""
                    )
                )
            }
        }
    }

    private fun prepareCallWithSimAndConfirm(
        contact: ContactMatch,
        simQuery: String?
    ): ExecutionOutcome {
        val activeSims = SimHelper.getActiveSims(context)

        if (!simQuery.isNullOrBlank()) {
            val matchedSim = SimHelper.resolveSimQuery(context, simQuery)
            if (matchedSim == null) {
                return ExecutionOutcome.Executed(
                    ActionResult.Failure("SIM not found: \"$simQuery\"")
                )
            }
            return ExecutionOutcome.NeedsConfirmation(
                PendingConfirmation(
                    summary = "Call ${contact.displayName} (${contact.phoneNumber}) via ${matchedSim.label()}?",
                    execute = {
                        IntentActions.callContact(
                            context,
                            contact.displayName,
                            contact.phoneNumber,
                            matchedSim.subscriptionId
                        )
                    }
                )
            )
        }

        val defaultCallSubId = SimHelper.getEffectiveDefaultCallSubId(context)
        if (defaultCallSubId == SubscriptionManager.INVALID_SUBSCRIPTION_ID && activeSims.size >= 2) {
            return ExecutionOutcome.NeedsChoice(
                summary = "Pick SIM to call ${contact.displayName} (${contact.phoneNumber}):",
                options = activeSims.map { sim ->
                    ChoiceOption(sim.label()) {
                        ExecutionOutcome.NeedsConfirmation(
                            PendingConfirmation(
                                summary = "Call ${contact.displayName} (${contact.phoneNumber}) via ${sim.label()}?",
                                execute = {
                                    IntentActions.callContact(
                                        context,
                                        contact.displayName,
                                        contact.phoneNumber,
                                        sim.subscriptionId
                                    )
                                }
                            )
                        )
                    }
                }
            )
        }

        val simLabel = activeSims.firstOrNull { it.subscriptionId == defaultCallSubId }?.label()
            ?: activeSims.firstOrNull()?.label()
            ?: "Default SIM"
        val subId = if (defaultCallSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            defaultCallSubId
        } else {
            activeSims.firstOrNull()?.subscriptionId
        }

        return ExecutionOutcome.NeedsConfirmation(
            PendingConfirmation(
                summary = "Call ${contact.displayName} (${contact.phoneNumber}) via $simLabel?",
                execute = {
                    val res = IntentActions.callContact(
                        context,
                        contact.displayName,
                        contact.phoneNumber,
                        subId
                    )
                    if (res is ActionResult.Success) SafetyGuardrails.recordCallPlaced()
                    res
                }
            )
        )
    }

    private fun checkMessageAccessAndHeadset(): ActionResult.Failure? {
        if (!PermissionHelper.isNotificationListenerEnabled(context)) {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return ActionResult.Failure("Grant Notification access for Kriya, then try again")
        }
        if (SettingsStore.isReadMessagesHeadsetOnly(context) &&
            !HeadsetAudioHelper.hasAnyHeadsetMic(context)
        ) {
            return ActionResult.Failure("Connect a headset to read messages aloud")
        }
        return null
    }

    fun handleReadMessages(senderQuery: String?, offset: Int = 0): ActionResult {
        checkMessageAccessAndHeadset()?.let { return it }
        val all = if (senderQuery.isNullOrBlank()) {
            MessageMemoryStore.getAll()
        } else {
            val resolvedAlias = contactResolver.resolveAlias(senderQuery)
            val direct = MessageMemoryStore.findBySender(senderQuery)
            if (direct.isNotEmpty()) direct else MessageMemoryStore.findBySender(resolvedAlias)
        }
        if (all.isEmpty()) {
            val msg = if (senderQuery.isNullOrBlank()) "No new messages" else "No messages from $senderQuery"
            return ActionResult.Success(msg)
        }
        val slice = all.drop(offset).take(3)
        if (slice.isEmpty()) {
            return ActionResult.Success("No more messages")
        }
        val spoken = slice.joinToString(". ") { "${it.sender} on ${it.appLabel}: ${it.text}" }
        val hasMore = offset + slice.size < all.size
        return ActionResult.Success(if (hasMore) "$spoken. Read more?" else spoken)
    }

    private fun handleWhoMessaged(): ActionResult {
        checkMessageAccessAndHeadset()?.let { return it }
        val all = MessageMemoryStore.getAll()
        if (all.isEmpty()) return ActionResult.Success("No new messages")
        val grouped = all.groupBy { it.sender }
            .entries
            .joinToString(", ") { (sender, list) ->
                if (list.size > 1) "$sender (${list.size})" else sender
            }
        return ActionResult.Success("Messages from: $grouped")
    }

    private fun handleReplyMessage(senderQuery: String?, replyText: String): ExecutionOutcome {
        val targetQuery = senderQuery ?: MessageMemoryStore.lastSenderForReply
        if (targetQuery.isNullOrBlank()) {
            return ExecutionOutcome.Executed(
                ActionResult.Failure("Who should I reply to? Say e.g. \"reply okay to Ravi\"")
            )
        }

        val notifItem = MessageMemoryStore.findBySender(targetQuery).firstOrNull()
            ?: MessageMemoryStore.findBySender(contactResolver.resolveAlias(targetQuery)).firstOrNull()

        if (notifItem != null && notifItem.replyIntent != null && notifItem.remoteInput != null) {
            SafetyGuardrails.canSendMessage(context)?.let { limitMsg ->
                return ExecutionOutcome.Executed(ActionResult.Failure(limitMsg))
            }
            return ExecutionOutcome.NeedsConfirmation(
                PendingConfirmation(
                    summary = "Reply to ${notifItem.sender} on ${notifItem.appLabel}: \"$replyText\"?",
                    execute = {
                        if (MessageMemoryStore.sendInlineReply(context, notifItem, replyText)) {
                            SafetyGuardrails.recordMessageSent()
                            ActionResult.Success("Replied to ${notifItem.sender}")
                        } else {
                            ActionResult.Failure("Inline reply failed")
                        }
                    }
                )
            )
        }

        // Fall back to existing WhatsApp send flow
        val contact = contactResolver.resolve(targetQuery)
            ?: return ExecutionOutcome.Executed(
                ActionResult.Failure("No active notification or contact found for \"$targetQuery\"")
            )
        return ExecutionOutcome.NeedsConfirmation(
            PendingConfirmation(
                summary = "Send WhatsApp to ${contact.displayName}: \"$replyText\"?",
                execute = {
                    IntentActions.openWhatsAppChat(
                        context,
                        contact.displayName,
                        contact.phoneNumber,
                        replyText,
                        autoTapSend = true,
                        useBusiness = false
                    )
                }
            )
        )
    }
}
