package com.controlresell.cli.items

import com.controlresell.cli.CliEnvironment
import com.controlresell.cli.output.*
import com.controlresell.sdk.generated.models.PurchasePriceApplication
import com.controlresell.sdk.generated.models.PurchasePriceApplicationRequest
import com.controlresell.sdk.generated.models.PurchasePriceRule
import com.controlresell.sdk.generated.models.PurchasePriceSimulation
import com.controlresell.sdk.generated.models.PurchasePriceSimulationRequest
import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.command.SuspendingNoOpCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.*
import com.github.ajalt.clikt.parameters.types.long
import com.github.ajalt.mordant.terminal.Terminal
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toPath

internal class PurchasePricesGroup(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "purchase-prices") {
    override fun help(context: Context) =
        "Fill in the empty purchase prices of your stock with a grid of rules. A rule matches an item whose name holds at least one term of every group of allOf and no term of noneOf " +
            "(a term matches at the start of a word, case and accents ignored); the first matching rule wins. Only empty prices are written."
    init { subcommands(SimulatePurchasePrices(environment), ApplyPurchasePrices(environment)) }
}

/** The grid: a JSON file with the array of rules, such as `[{"allOf":[["shirt","t-shirt"]],"price":{"amount":"3.00","currency":"EUR"}}]`. */
private fun readRules(path: String): List<PurchasePriceRule> {
    val file = path.toPath()
    val metadata = FileSystem.SYSTEM.metadataOrNull(file)
    if (metadata == null || !metadata.isRegularFile) throw UsageError("$path is not a file.")
    val text = try { FileSystem.SYSTEM.read(file) { readUtf8() } } catch (_: okio.IOException) { throw UsageError("Cannot read $path.") }
    val rules = try { Json.decodeFromString(ListSerializer(PurchasePriceRule.serializer()), text) }
        catch (_: SerializationException) { throw UsageError("$path must be a JSON array of rules: {\"allOf\": [[\"term\"]], \"noneOf\": [\"term\"], \"price\": {\"amount\": \"3.00\", \"currency\": \"EUR\"}, \"name\": \"label\"}.") }
        catch (_: IllegalArgumentException) { throw UsageError("$path must be a JSON array of rules.") }
    if (rules.isEmpty()) throw UsageError("$path holds no rule.")
    rules.forEachIndexed { index, rule ->
        val number = index + 1
        if (rule.allOf.isEmpty() || rule.allOf.any { group -> group.isEmpty() || group.any { it.isBlank() } }) throw UsageError("Rule $number of $path: allOf needs groups of terms, none empty.")
        if (rule.noneOf?.any { it.isBlank() } == true) throw UsageError("Rule $number of $path: noneOf cannot hold an empty term.")
        parseMoney("The price of rule $number", rule.price.amount, rule.price.currency)
    }
    return rules.map { it.copy(price = it.price.copy(currency = it.price.currency.uppercase())) }
}

private class SimulatePurchasePrices(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "simulate") {
    private val rules by option("--rules", help = "A JSON file with the array of rules, in order.").required()
    private val offset by option("--offset", help = "Where to start in the lists of ambiguous and unmatched items (the nextOffset of the previous page).").long()
    private val limit by option("--limit", help = "How many ambiguous and unmatched items to list, up to 100.").long()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Read the whole stock and say what the grid would write, without writing anything. Needs the items:read scope."
    override suspend fun run() {
        val grid = readRules(rules)
        if (offset != null && offset!! < 0) throw UsageError("--offset cannot be negative.")
        if (limit != null && limit !in 1L..100L) throw UsageError("--limit must be 1 to 100.")
        environment.sdk().use { client ->
            show(client.items.simulatePurchasePrices(PurchasePriceSimulationRequest(rules = grid, offset = offset, limit = limit)), json) { simulation(it, terminal) }
        }
    }
}

private class ApplyPurchasePrices(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "apply") {
    private val rules by option("--rules", help = "A JSON file with the array of rules, in order.").required()
    private val itemIds by option("--item-id", help = "A chosen item to write, as a test (1 to 50). Repeat it for several. Without it, the next batch of items is written.").long().multiple()
    private val batchSize by option("--batch-size", help = "How many items the batch writes, 1 to 500 (200 by default).").long()
    private val write by WriteOptions()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Write the grid's purchase prices, only where they are empty, and read them back: the next batch of items, or the items you choose. " +
            "Run it again with the same grid until remaining is 0. Needs the items:write scope."
    override suspend fun run() {
        val grid = readRules(rules)
        if (itemIds.size > 50) throw UsageError("--item-id is given at most 50 times.")
        if (itemIds.any { it < 1 }) throw UsageError("--item-id must be 1 or more.")
        if (itemIds.isNotEmpty() && batchSize != null) throw UsageError("--item-id and --batch-size cannot go together.")
        if (batchSize != null && batchSize !in 1L..500L) throw UsageError("--batch-size must be 1 to 500.")
        environment.sdk().use { client ->
            show(client.items.applyPurchasePrices(write.key(), PurchasePriceApplicationRequest(rules = grid, itemIds = itemIds.takeIf { it.isNotEmpty() },
                batchSize = batchSize)), json) { application(it, terminal) }
        }
    }
}

private fun simulation(simulation: PurchasePriceSimulation, terminal: Terminal): String {
    fun count(value: com.controlresell.sdk.generated.models.PurchasePriceCount) = "${value.total} (${value.unsold} unsold, ${value.sold} sold)"
    val parts = mutableListOf(sheet(
        "Items" to simulation.items.toString(),
        "To write" to count(simulation.toWrite),
        "Already set" to count(simulation.alreadySet),
        "Unmatched" to count(simulation.unmatched),
        "Ambiguous" to simulation.ambiguous.toString(),
        "Next offset" to simulation.nextOffset?.toString(),
    ))
    if (simulation.rules.isNotEmpty()) parts += terminal.table(listOf("Rule", "Name", "Price", "To write", "Already set", "Examples"), simulation.rules.map { rule ->
        listOf(rule.rule.toString(), rule.name, money(rule.price), rule.toWrite.total.toString(), rule.alreadySet.toString(), short(rule.examples.joinToString(", ") { it.name }, 50))
    }, empty = "")
    if (simulation.ambiguousItems.isNotEmpty()) parts += "Ambiguous items\n" + terminal.table(listOf("ID", "Name", "Sold", "Rules"),
        simulation.ambiguousItems.map { listOf(it.id.toString(), short(it.name), yesNo(it.sold), it.rules.joinToString(", ")) }, empty = "")
    if (simulation.unmatchedItems.isNotEmpty()) parts += "Unmatched items\n" + terminal.table(listOf("ID", "Name", "Sold"),
        simulation.unmatchedItems.map { listOf(it.id.toString(), short(it.name), yesNo(it.sold)) }, empty = "")
    return parts.joinToString("\n\n")
}

private fun application(application: PurchasePriceApplication, terminal: Terminal): String {
    val parts = mutableListOf(sheet("Written" to application.written.toString(), "Remaining" to application.remaining.toString()))
    if (application.items.isNotEmpty()) parts += terminal.table(listOf("ID", "Name", "Rule", "Before", "After"), application.items.map {
        listOf(it.id.toString(), short(it.name), it.rule.toString(), money(it.before), money(it.after))
    }, empty = "")
    if (application.skipped.isNotEmpty()) parts += "Skipped\n" + terminal.table(listOf("ID", "Reason"), application.skipped.map { listOf(it.id.toString(), it.reason) }, empty = "")
    if (application.errors.isNotEmpty()) parts += "Errors\n" + terminal.table(listOf("ID", "Reason"), application.errors.map { listOf(it.id.toString(), it.reason) }, empty = "")
    return parts.joinToString("\n\n")
}
