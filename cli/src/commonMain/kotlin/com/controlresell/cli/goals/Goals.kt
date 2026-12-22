package com.controlresell.cli.goals

import com.controlresell.cli.CliEnvironment
import com.controlresell.cli.output.*
import com.controlresell.sdk.generated.models.Goals as GoalsModel
import com.controlresell.sdk.generated.models.GoalsUpdateRequest
import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.command.SuspendingNoOpCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.options.*
import com.github.ajalt.clikt.parameters.types.long

internal class Goals(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "goals") {
    override fun help(context: Context) = "The seller's goals, as Settings > My goals shows them in the app (they only change what its widgets show)."
    init { subcommands(GetGoals(environment), UpdateGoals(environment)) }
}

private class GetGoals(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "get") {
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Show the goals: a goal is empty until set."
    override suspend fun run() = environment.sdk().use { client -> show(client.me.getGoals(), json) { goals(it) } }
}

private class UpdateGoals(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "update") {
    private val monthlyRevenue by option("--monthly-revenue", help = "The revenue to reach each calendar month, in EUR, from 1 to 1000000, such as 2500 or 2500.50.")
    private val dailyPublications by option("--daily-publications", help = "The publications to reach each day, a whole number from 1 to 500.").long()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Change the goals; a goal you leave out keeps its value, and clearing a goal is not available from the CLI yet. Needs the items:write scope."
    override suspend fun run() {
        if (monthlyRevenue == null && dailyPublications == null) throw UsageError("Give --monthly-revenue or --daily-publications.")
        val revenue = monthlyRevenue?.let { parseMoney("--monthly-revenue", it).also { money -> if (money.amount.toDouble() !in 1.0..1_000_000.0) throw UsageError("--monthly-revenue must be from 1 to 1000000.") } }
        if (dailyPublications != null && dailyPublications !in 1L..500L) throw UsageError("--daily-publications must be a whole number from 1 to 500.")
        environment.sdk().use { client ->
            show(client.me.updateGoals(GoalsUpdateRequest(monthlyRevenue = revenue, dailyPublications = dailyPublications)), json) { goals(it) }
        }
    }
}

internal fun goals(goals: GoalsModel) = sheet(
    "Monthly revenue" to (money(goals.monthlyRevenue) ?: "not set"),
    "Daily publications" to (goals.dailyPublications?.toString() ?: "not set"),
    "Updated" to date(goals.updatedAt),
)
