package com.controlresell.cli.subscription

import com.controlresell.cli.CliEnvironment
import com.controlresell.cli.output.*
import com.controlresell.sdk.generated.models.Subscription as SubscriptionModel
import com.controlresell.sdk.generated.models.SubscriptionCancellationRequest
import com.controlresell.sdk.generated.models.SubscriptionPauseRequest
import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.command.SuspendingNoOpCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.options.*
import com.github.ajalt.clikt.parameters.types.int

internal class Subscription(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "subscription") {
    override fun help(context: Context) = "The seller's ControlResell subscription."
    init {
        subcommands(GetSubscription(environment), CancelSubscription(environment), UndoCancellation(environment), PauseSubscription(environment),
            ResumeSubscription(environment))
    }
}

private class GetSubscription(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "get") {
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Show the subscription: its state and dates, the plans held, each limit with what is used, and the features."
    override suspend fun run() = environment.sdk().use { client -> show(client.me.getSubscription(), json) { subscription(it) } }
}

private class CancelSubscription(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "cancel") {
    private val reason by option("--reason", help = "Why you cancel, as the app's cancellation asks it.").required()
    private val comment by option("--comment", help = "A comment.")
    private val competitor by option("--competitor", help = "The competitor you switch to.")
    private val missingFeature by option("--missing-feature", help = "The feature you miss.")
    private val yes by option("--yes", "-y", help = "Cancel without asking for confirmation.").flag()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Cancel the subscription at the end of the period paid; the accounts keep running until then and nothing is refunded. " +
            "cr subscription undo-cancellation withdraws it until that date. Needs the subscription:write scope."
    override suspend fun run() {
        if (reason.isBlank()) throw UsageError("--reason cannot be empty.")
        confirm("Cancel your ControlResell subscription at the end of the period paid?", yes)
        environment.sdk().use { client ->
            show(client.me.cancelSubscription(SubscriptionCancellationRequest(reason = reason, comment = comment, competitor = competitor,
                missingFeature = missingFeature)), json) { subscription(it) }
        }
    }
}

private class UndoCancellation(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "undo-cancellation") {
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Withdraw the scheduled cancellation, as long as its date has not passed: the subscription renews again. Needs the subscription:write scope."
    override suspend fun run() = environment.sdk().use { client -> show(client.me.undoSubscriptionCancellation(), json) { subscription(it) } }
}

private class PauseSubscription(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "pause") {
    private val months by option("--months", help = "The length of the pause, 1 or 2 months. It starts at the end of the period paid.").int().required()
    private val yes by option("--yes", "-y", help = "Pause without asking for confirmation.").flag()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Pause the subscription: no invoice during the pause, the marketplace accounts are disconnected and the AI stops; stock, listings and settings are kept. " +
            "Only a plainly active monthly subscription is paused. Needs the subscription:write scope."
    override suspend fun run() {
        if (months !in 1..2) throw UsageError("--months must be 1 or 2.")
        confirm("Pause the subscription for $months month(s)? The marketplace accounts are disconnected and the AI stops.", yes)
        environment.sdk().use { client ->
            show(client.me.pauseSubscription(SubscriptionPauseRequest(months = months.toLong())), json) { subscription(it) }
        }
    }
}

private class ResumeSubscription(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "resume") {
    private val yes by option("--yes", "-y", help = "Resume without asking for confirmation.").flag()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "End the pause, or cancel it before it starts. A running pause ends now: a new cycle starts today and is billed in full today. Needs the subscription:write scope."
    override suspend fun run() {
        confirm("End the pause now? A running pause starts a new cycle today, billed in full today.", yes)
        environment.sdk().use { client -> show(client.me.resumeSubscription(), json) { subscription(it) } }
    }
}

internal fun subscription(subscription: SubscriptionModel) = sheet(
    "State" to subscription.state,
    "Trial days left" to subscription.trialDaysRemaining?.toString(),
    "Period ends" to date(subscription.currentPeriodEnd),
    "Cancels at" to date(subscription.cancelAt),
    "Pause starts" to date(subscription.pauseStartsAt),
    "Resumes" to date(subscription.resumesAt),
    "Billing interval" to subscription.billingInterval,
    "Renewal amount" to money(subscription.renewalAmount),
    "Plans" to subscription.plans.joinToString(", ") { "${it.name} x${it.quantity}" },
    "Limits" to subscription.limits.joinToString(", ") { limit ->
        "${limit.name} ${limit.used}/${limit.included ?: "unlimited"}" + (limit.period?.let { " per $it" } ?: "")
    },
    "Features" to subscription.features.filter { it.included }.joinToString(", ") { it.name },
)
