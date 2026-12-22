package com.controlresell.cli.accounts

import com.controlresell.cli.CliEnvironment
import com.controlresell.cli.output.*
import com.controlresell.sdk.generated.models.Account
import com.controlresell.sdk.generated.models.ClosetPromotion
import com.controlresell.sdk.generated.models.ClosetPromotionAutoRequest
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.parameters.types.boolean
import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.command.SuspendingNoOpCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.*
import com.github.ajalt.mordant.terminal.Terminal
import io.ktor.client.statement.bodyAsText

internal class Accounts(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "accounts") {
    override fun help(context: Context) = "The seller's marketplace accounts."
    init {
        subcommands(ListAccounts(environment), GetAccount(environment), DeleteAccount(environment), UnlockAccount(environment),
            LiftRestriction(environment), ClosetPromotionStatus(environment), ClosetPromotionAuto(environment))
    }
}

private class ListAccounts(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "list") {
    private val paging by Paging()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "List the marketplace accounts."
    override suspend fun run() = environment.sdk().use { client ->
        printList(paging, json, fetch = { cursor, limit ->
            fetchPage(client.accounts.listAccounts(limit = limit, cursor = cursor), { it.`data` }, { it.nextCursor }, json)
        }, render = { accounts ->
            terminal.table(listOf("ID", "Platform", "Name", "Status"), accounts.map { listOf(it.id, it.platform, it.name, it.status) },
                empty = "No accounts.")
        })
    }
}

private class GetAccount(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "get") {
    private val id by argument(help = "The account's identifier.")
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Show one marketplace account."
    override suspend fun run() = environment.sdk().use { client ->
        val response = client.accounts.getAccount(id)
        if (json) echo(response.response.bodyAsText().trim()) else echo(account(response.body()))
    }
}

private class DeleteAccount(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "delete") {
    private val id by argument(help = "The account's identifier.")
    private val name by option("--name", help = "The account's name, as cr accounts get shows it, letter for letter (the safeguard against deleting the wrong account).").required()
    private val yes by option("--yes", "-y", help = "Delete without asking for confirmation.").flag()
    override fun help(context: Context) =
        "Delete a marketplace account from ControlResell: nothing is published or answered on it any more and its scheduled actions are cancelled; " +
            "its listings stay online on the marketplace. This cannot be undone. Needs the accounts:delete scope."
    override suspend fun run() {
        if (name.isBlank()) throw UsageError("--name cannot be empty.")
        confirm("Delete account $id ($name) from ControlResell? This cannot be undone.", yes)
        environment.sdk().use { client -> client.accounts.deleteAccount(id, name) }
        echo("Deleted account $id.")
    }
}

private class UnlockAccount(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "unlock") {
    private val id by argument(help = "The account's identifier.")
    override fun help(context: Context) =
        "Unlock an account whose status is LOCKED: it goes back to CONNECTED. If the marketplace really locked it, the next connection locks it again. Needs the accounts:write scope."
    override suspend fun run() {
        environment.sdk().use { client -> client.accounts.unlockAccount(id) }
        echo("Unlocked account $id.")
    }
}

private class LiftRestriction(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "lift-restriction") {
    private val id by argument(help = "The account's identifier.")
    override fun help(context: Context) =
        "Lift the listing restriction ControlResell still holds on an account, once the marketplace has lifted it on its side. Needs the accounts:write scope."
    override suspend fun run() {
        environment.sdk().use { client -> client.accounts.liftAccountRestriction(id) }
        echo("Lifted the restriction of account $id.")
    }
}

private class ClosetPromotionStatus(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "closet-promotion") {
    private val id by argument(help = "The Vinted account's identifier.")
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Show the Vitrine (closet promotion) of a Vinted account: whether it runs and until when, the automatic Vitrine and the history. Needs the accounts:read scope."
    override suspend fun run() = environment.sdk().use { client ->
        show(client.accounts.getClosetPromotion(id), json) { closetPromotion(it, terminal) }
    }
}

private class ClosetPromotionAuto(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "closet-promotion-auto") {
    private val id by argument(help = "The Vinted account's identifier.")
    private val enabled by option("--enabled", help = "true: buy a new Vitrine at the end of each one (needs a Business plan or above, charged by Vinted); false: stop.").boolean().required()
    private val yes by option("--yes", "-y", help = "Switch it on without asking for confirmation.").flag()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Switch the automatic Vitrine of a Vinted account on or off. Switching it on asks for confirmation, as Vinted charges each Vitrine. Needs the closet_promotion:write scope."
    override suspend fun run() {
        if (enabled) confirm("Buy a new Vitrine for account $id at the end of each one? Vinted charges for it.", yes)
        environment.sdk().use { client ->
            show(client.accounts.setClosetPromotionAuto(id, ClosetPromotionAutoRequest(enabled = enabled)), json) { closetPromotion(it, terminal) }
        }
    }
}

internal fun closetPromotion(promotion: ClosetPromotion, terminal: Terminal): String {
    val summary = sheet(
        "Account" to promotion.accountId,
        "Active" to (yesNo(promotion.active) ?: "unknown"),
        "Ends" to date(promotion.endsAt),
        "Read at" to date(promotion.readAt),
        "Automatic" to yesNo(promotion.auto),
        "Automatic suspended" to date(promotion.autoSuspendedAt),
        "Automatic allowed" to yesNo(promotion.autoAllowed),
        "Pending" to yesNo(promotion.pending),
        "Can buy now" to yesNo(promotion.canBuy),
    )
    if (promotion.history.isEmpty()) return summary
    val history = terminal.table(listOf("Source", "Status", "Requested", "Ends", "Paid", "Normal price", "Discount %"), promotion.history.map {
        listOf(it.source, it.status, date(it.requestedAt), date(it.endsAt), money(it.paidPrice), money(it.normalPrice), it.discountPercent?.toString())
    }, empty = "")
    return "$summary\n\nHistory\n$history"
}

internal fun account(account: Account) = sheet(
    "ID" to account.id,
    "Platform" to account.platform,
    "Name" to account.name,
    "Status" to account.status,
    "Status changed" to date(account.statusChangedAt),
    "Lock reason" to account.lockReason,
    "Cooldown ends" to date(account.cooldownEndsAt),
    "Restricted until" to date(account.restrictedUntil),
    "Locale" to account.locale,
    "Available balance" to money(account.availableBalance),
    "Pending balance" to money(account.pendingBalance),
)
