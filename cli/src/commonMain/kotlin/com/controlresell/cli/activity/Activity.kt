package com.controlresell.cli.activity

import com.controlresell.cli.CliEnvironment
import com.controlresell.cli.output.*
import com.controlresell.sdk.generated.models.ActivityEvent
import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.command.SuspendingNoOpCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.*

internal class Activity(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "activity") {
    override fun help(context: Context) = "What ControlResell did and plans on the seller's accounts."
    init { subcommands(ListActivity(environment)) }
}

private class ListActivity(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "list") {
    private val from by option("--from", help = "Only the events at or after this instant (inclusive), ISO-8601 with its offset, such as 2026-10-01T00:00:00Z. Default: the last 7 days.")
    private val to by option("--to", help = "Only the events before this instant (exclusive), ISO-8601 with its offset. Default: the day to come.")
    private val kinds by option("--kind", help = "Only this kind of event. Repeat it for several.").multiple()
    private val account by option("--account", help = "Only the events of this marketplace account.")
    private val paging by Paging()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "List the activity feed of the app, most recent first: each publication, republication, price drop, message or offer, done, planned, late, failed or canceled. " +
            "Needs the items:read scope; the messages also need conversations:read and the sales orders:read."
    override suspend fun run() {
        val (start, end) = window(from, to)
        if (kinds.any { it.isBlank() }) throw UsageError("--kind cannot be empty.")
        environment.sdk().use { client ->
            printList(paging, json, fetch = { cursor, limit ->
                fetchPage(client.activity.listActivity(limit = limit, cursor = cursor, from = start, to = end,
                    kinds = kinds.takeIf { it.isNotEmpty() }, accountId = account), { it.`data` }, { it.nextCursor }, json)
            }, render = { events ->
                terminal.table(listOf("ID", "Kind", "Status", "At", "Account", "Item", "Detail"), events.map(::row), empty = "No activity.")
            })
        }
    }
}

private fun row(event: ActivityEvent) = listOf(
    event.id, event.kind, event.status, date(event.at), event.accountId,
    event.item?.let { "${it.id} ${short(it.title, 40)}" },
    short(event.failure?.code ?: event.cancelReason ?: event.lateReason ?: event.message?.preview
        ?: event.priceChange?.let { "${money(it.from)} -> ${money(it.to)}" }, 50),
)
