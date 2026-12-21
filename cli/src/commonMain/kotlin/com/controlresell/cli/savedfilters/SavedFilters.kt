package com.controlresell.cli.savedfilters

import com.controlresell.cli.CliEnvironment
import com.controlresell.cli.output.*
import com.controlresell.sdk.generated.models.CountRange
import com.controlresell.sdk.generated.models.DateRange
import com.controlresell.sdk.generated.models.MoneyRange
import com.controlresell.sdk.generated.models.SavedFilter
import com.controlresell.sdk.generated.models.SavedFilterCreateRequest
import com.controlresell.sdk.generated.models.SavedFilterCriteria
import com.controlresell.sdk.generated.models.SavedFilterUpdateRequest
import com.controlresell.sdk.generated.models.TimeRange
import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.command.SuspendingNoOpCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.groups.OptionGroup
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.*
import com.github.ajalt.clikt.parameters.types.long
import kotlinx.serialization.json.Json
import kotlin.time.Instant

internal class SavedFilters(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "saved-filters") {
    override fun help(context: Context) = "The seller's saved filters: the criteria a case of a preference (negotiation, favorite messages, AI messages) applies to."
    init { subcommands(ListSavedFilters(environment), CreateSavedFilter(environment), UpdateSavedFilter(environment), DeleteSavedFilter(environment)) }
}

private val TRANSACTION_TYPES = setOf("SALE", "PURCHASE")

/** The criteria of a saved filter, shared by `create` and `update`. */
private class Criteria : OptionGroup() {
    val accounts by option("--account", help = "A marketplace account. Repeat it for several.").multiple()
    val platforms by option("--platform", help = "A marketplace, such as VINTED. Repeat it for several.").multiple()
    val transactionType by option("--transaction-type", help = "SALE or PURCHASE.")
    val categories by option("--category-id", help = "A category's identifier. Repeat it for several.").long().multiple()
    val brands by option("--brand-id", help = "A brand's identifier. Repeat it for several.").long().multiple()
    val sizes by option("--size-id", help = "A size's identifier. Repeat it for several.").long().multiple()
    val labels by option("--label-id", help = "A label's identifier. Repeat it for several.").long().multiple()
    val minPrice by option("--min-price", help = "The lowest asking price, such as 5 or 12.50.")
    val maxPrice by option("--max-price", help = "The highest asking price.")
    val currency by option("--currency", help = "The currency of the prices (default EUR).").default("EUR")
    val minFavorites by option("--min-favorites", help = "The fewest favorites.").long()
    val maxFavorites by option("--max-favorites", help = "The most favorites.").long()
    val minViews by option("--min-views", help = "The fewest views.").long()
    val maxViews by option("--max-views", help = "The most views.").long()
    val purchasedFrom by option("--purchased-from", help = "Bought at or after this instant, ISO-8601 with its offset.")
    val purchasedTo by option("--purchased-to", help = "Bought before this instant, ISO-8601 with its offset.")
    val soldFrom by option("--sold-from", help = "Sold at or after this instant, ISO-8601 with its offset.")
    val soldTo by option("--sold-to", help = "Sold before this instant, ISO-8601 with its offset.")
    val timeRanges by option("--time-range", help = "A time of day, as HH:MM-HH:MM such as 08:00-12:00. Repeat it for several.").multiple()

    fun toCriteria(): SavedFilterCriteria {
        if (accounts.any { it.isBlank() } || platforms.any { it.isBlank() }) throw UsageError("--account and --platform cannot be empty.")
        if (transactionType != null && transactionType!!.uppercase() !in TRANSACTION_TYPES) throw UsageError("--transaction-type must be SALE or PURCHASE.")
        val low = minPrice?.let { parseMoney("--min-price", it, currency) }
        val high = maxPrice?.let { parseMoney("--max-price", it, currency) }
        if (low != null && high != null && low.amount.toDouble() > high.amount.toDouble()) throw UsageError("--min-price must not be above --max-price.")
        val price = if (low == null && high == null) null else MoneyRange(min = low, max = high)
        val favorites = counts("--min-favorites", minFavorites, "--max-favorites", maxFavorites)?.let { CountRange(min = it.first, max = it.second) }
        val views = counts("--min-views", minViews, "--max-views", maxViews)?.let { CountRange(min = it.first, max = it.second) }
        val purchase = dates("--purchased-from", purchasedFrom, "--purchased-to", purchasedTo)?.let { DateRange(from = it.first, to = it.second) }
        val sale = dates("--sold-from", soldFrom, "--sold-to", soldTo)?.let { DateRange(from = it.first, to = it.second) }
        val criteria = SavedFilterCriteria(
            accountIds = accounts.takeIf { it.isNotEmpty() }, platforms = platforms.takeIf { it.isNotEmpty() },
            transactionType = transactionType?.uppercase(), categoryIds = categories.takeIf { it.isNotEmpty() },
            brandIds = brands.takeIf { it.isNotEmpty() }, sizeIds = sizes.takeIf { it.isNotEmpty() }, labelIds = labels.takeIf { it.isNotEmpty() },
            estimatedPrice = price, favoritesCount = favorites, viewsCount = views, purchaseDate = purchase, sellingDate = sale,
            timeRanges = timeRanges.takeIf { it.isNotEmpty() }?.map(::timeRange),
        )
        if (criteria == SavedFilterCriteria()) throw UsageError("Give at least one criterion, such as --platform VINTED or --min-price 10.")
        return criteria
    }

    private fun counts(lowOption: String, low: Long?, highOption: String, high: Long?): Pair<Long?, Long?>? {
        if (low == null && high == null) return null
        if ((low != null && low < 0) || (high != null && high < 0)) throw UsageError("$lowOption and $highOption cannot be negative.")
        if (low != null && high != null && low > high) throw UsageError("$lowOption must not be above $highOption.")
        return low to high
    }

    private fun dates(fromOption: String, from: String?, toOption: String, to: String?): Pair<Instant?, Instant?>? {
        if (from == null && to == null) return null
        val start = from?.let { parseInstant(fromOption, it) }
        val end = to?.let { parseInstant(toOption, it) }
        if (start != null && end != null && end <= start) throw UsageError("$toOption must be after $fromOption.")
        return start to end
    }

    private fun timeRange(value: String): TimeRange {
        val match = Regex("""([01]\d|2[0-3]):[0-5]\d-([01]\d|2[0-3]):[0-5]\d""").matchEntire(value)
            ?: throw UsageError("--time-range must be HH:MM-HH:MM, such as 08:00-12:00.")
        return TimeRange(from = match.value.substringBefore('-'), to = match.value.substringAfter('-'))
    }
}

private class ListSavedFilters(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "list") {
    private val paging by Paging()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "List the saved filters with their criteria. Needs the items:read scope."
    override suspend fun run() = environment.sdk().use { client ->
        printList(paging, json, fetch = { cursor, limit ->
            fetchPage(client.savedFilters.listSavedFilters(limit = limit, cursor = cursor), { it.`data` }, { it.nextCursor }, json)
        }, render = { filters ->
            terminal.table(listOf("ID", "Criteria"), filters.map { listOf(it.id, criteriaText(it.criteria)) }, empty = "No saved filters.")
        })
    }
}

private class CreateSavedFilter(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "create") {
    private val criteria by Criteria()
    private val write by WriteOptions()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Create a saved filter and print its identifier: put it in the savedFiltersId of a case, then write the preference. Needs the items:write scope."
    override suspend fun run() {
        val request = SavedFilterCreateRequest(criteria = criteria.toCriteria())
        environment.sdk().use { client -> show(client.savedFilters.createSavedFilter(write.key(), request), json) { savedFilter(it) } }
    }
}

private class UpdateSavedFilter(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "update") {
    private val id by argument(help = "The saved filter's identifier.")
    private val criteria by Criteria()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Replace the criteria of a saved filter: give every criterion to keep (cr saved-filters list shows them), a criterion left out is removed. Needs the items:write scope."
    override suspend fun run() {
        val request = SavedFilterUpdateRequest(criteria = criteria.toCriteria())
        environment.sdk().use { client -> show(client.savedFilters.updateSavedFilter(id, request), json) { savedFilter(it) } }
    }
}

private class DeleteSavedFilter(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "delete") {
    private val id by argument(help = "The saved filter's identifier.")
    private val yes by option("--yes", "-y", help = "Delete without asking for confirmation.").flag()
    override fun help(context: Context) =
        "Delete a saved filter; a case that points at it is no longer chosen for any item. This cannot be undone. Needs the items:write scope."
    override suspend fun run() {
        confirm("Delete saved filter $id? This cannot be undone.", yes)
        environment.sdk().use { client -> client.savedFilters.deleteSavedFilter(id) }
        echo("Deleted saved filter $id.")
    }
}

private fun criteriaText(criteria: SavedFilterCriteria) = Json.encodeToString(SavedFilterCriteria.serializer(), criteria)

internal fun savedFilter(filter: SavedFilter) = sheet("ID" to filter.id, "Criteria" to criteriaText(filter.criteria))
