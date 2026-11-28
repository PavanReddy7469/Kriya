package com.pavan.kriya.actions

import android.content.Context
import android.telephony.SubscriptionManager
import android.util.Log
import com.pavan.kriya.data.AppResolver
import com.pavan.kriya.data.ContactResolver
import com.pavan.kriya.data.SimHelper
import com.pavan.kriya.parser.CommandParser
import com.pavan.kriya.parser.ParsedCommand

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

sealed class ExecutionOutcome {
    data class Executed(val result: ActionResult) : ExecutionOutcome()
    data class NeedsConfirmation(val pending: PendingConfirmation) : ExecutionOutcome()
    data class NeedsSimChoice(
        val summary: String,
        val options: List<SimChoice>
    ) : ExecutionOutcome()
}

/**
 * Coordinates command parsing, contact/app resolution, confirmation gating, and execution.
 */
class ActionExecutor(private val context: Context) {

    private val contactResolver = ContactResolver(context)
    private val appResolver = AppResolver(context)

    fun handleCommand(rawInput: String): ExecutionOutcome {
        val cmd = CommandParser.parse(rawInput) { appQuery ->
            appResolver.resolve(appQuery) != null
        }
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

            is ParsedCommand.CallContact -> {
                val contact = contactResolver.resolve(cmd.contactQuery)
                if (contact == null) {
                    ExecutionOutcome.Executed(
                        ActionResult.Failure("Contact not found: \"${cmd.contactQuery}\"")
                    )
                } else {
                    ExecutionOutcome.NeedsConfirmation(
                        PendingConfirmation(
                            summary = "Call ${contact.displayName} (${contact.phoneNumber})?",
                            execute = {
                                IntentActions.callContact(
                                    context,
                                    contact.displayName,
                                    contact.phoneNumber
                                )
                            }
                        )
                    )
                }
            }

            is ParsedCommand.SendSms -> {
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
                                        IntentActions.sendSms(
                                            context,
                                            contact.displayName,
                                            contact.phoneNumber,
                                            finalMessage
                                        )
                                    }
                                )
                            )
                        }
                    }
                }
            }

            is ParsedCommand.SendWhatsApp -> {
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
                                IntentActions.openWhatsAppChat(
                                    context,
                                    contact.displayName,
                                    contact.phoneNumber,
                                    cmd.message,
                                    autoTapSend = true,
                                    useBusiness = cmd.useBusiness
                                )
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
}
