package com.controlresell.cli.notifications

import com.controlresell.cli.CliEnvironment
import com.controlresell.cli.output.*
import com.controlresell.sdk.generated.models.NotificationSettings
import com.controlresell.sdk.generated.models.NotificationSettingsUpdateRequest
import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.command.SuspendingNoOpCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.options.*
import com.github.ajalt.clikt.parameters.types.int

internal class Notifications(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "notifications") {
    override fun help(context: Context) = "The seller's notifications."
    init { subcommands(NotificationSettingsGroup(environment)) }
}

private class NotificationSettingsGroup(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "settings") {
    override fun help(context: Context) = "The notification settings, as Settings > Notifications shows them in the app."
    init { subcommands(GetNotificationSettings(environment), UpdateNotificationSettings(environment)) }
}

private class GetNotificationSettings(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "get") {
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Show the notification settings: each notification type, on or off, the hour of the daily recap and the accounts."
    override suspend fun run() = environment.sdk().use { client -> show(client.notifications.getNotificationSettings(), json) { settings(it) } }
}

private val RECAP_HOURS = setOf(0, 20, 21, 22, 23)

private class UpdateNotificationSettings(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "update") {
    private val switches by option("--switch", help = "A notification type and its state, as NAME=true|false, such as SOLD_ITEM=false. Repeat it for several; the types you leave out keep theirs.").multiple()
    private val recapHour by option("--daily-recap-hour", help = "The hour, in Paris, of the recap of the day: 20, 21, 22, 23, or 0 for midnight.").int()
    private val accounts by option("--account", help = "Only receive the notifications of this marketplace account. Repeat it for several; it replaces the list.").multiple()
    private val noAccounts by option("--no-accounts", help = "Receive the notifications of no account, the recaps included.").flag()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Change the notification settings; what you leave out keeps its value. Needs the items:write scope."
    override suspend fun run() {
        if (switches.map { it.substringBefore('=') }.let { it.toSet().size != it.size }) throw UsageError("--switch is given twice for the same notification.")
        val parsed = switches.associate { value ->
            val at = value.indexOf('=')
            val state = value.substring(at + 1).lowercase()
            if (at <= 0 || value.substring(0, at).isBlank() || state !in setOf("true", "false")) throw UsageError("--switch must be NAME=true or NAME=false, such as SOLD_ITEM=false.")
            value.substring(0, at) to (state == "true")
        }
        if (recapHour != null && recapHour !in RECAP_HOURS) throw UsageError("--daily-recap-hour must be 0, 20, 21, 22 or 23.")
        if (noAccounts && accounts.isNotEmpty()) throw UsageError("--no-accounts and --account cannot go together.")
        if (accounts.any { it.isBlank() }) throw UsageError("--account cannot be empty.")
        if (parsed.isEmpty() && recapHour == null && accounts.isEmpty() && !noAccounts) throw UsageError("Give at least one setting to change, such as --switch SOLD_ITEM=false.")
        environment.sdk().use { client ->
            show(client.notifications.updateNotificationSettings(NotificationSettingsUpdateRequest(
                switches = parsed.takeIf { it.isNotEmpty() }, dailyRecapHour = recapHour?.toLong(),
                accountIds = if (noAccounts) emptyList() else accounts.takeIf { it.isNotEmpty() })), json) { settings(it) }
        }
    }
}

internal fun settings(settings: NotificationSettings): String {
    val head = sheet("Daily recap hour" to settings.dailyRecapHour.toString(),
        "Accounts" to (settings.accountIds?.let { if (it.isEmpty()) "none" else it.joinToString(", ") } ?: "all"))
    val switches = settings.switches.entries.sortedBy { it.key }.map { (name, on) -> name to (if (on) "on" else "off") }
    return if (switches.isEmpty()) head else head + "\n\n" + sheet(*switches.toTypedArray())
}
