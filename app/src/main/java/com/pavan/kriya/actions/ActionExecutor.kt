package com.pavan.kriya.actions

import android.content.Context
import android.telephony.SubscriptionManager
import android.util.Log
import com.pavan.kriya.data.AppResolver
import com.pavan.kriya.data.ContactMatch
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

            is ParsedCommand.CallControl -> {
                ExecutionOutcome.Executed(
                    IntentActions.performCallControl(context, cmd.action)
                )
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
                    IntentActions.callContact(
                        context,
                        contact.displayName,
                        contact.phoneNumber,
                        subId
                    )
                }
            )
        )
    }
}
