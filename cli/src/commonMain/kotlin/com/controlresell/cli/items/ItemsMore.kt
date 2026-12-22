package com.controlresell.cli.items

import com.controlresell.cli.CliEnvironment
import com.controlresell.cli.output.*
import com.controlresell.sdk.generated.models.AiAnalysisSettings
import com.controlresell.sdk.generated.models.AiAnalysisSettingsUpdateRequest
import com.controlresell.sdk.generated.models.CancelActionRequest
import com.controlresell.sdk.generated.models.ItemAnalysis
import com.controlresell.sdk.generated.models.ItemAnalysisRequest
import com.controlresell.sdk.generated.models.ItemFromPhotosRequest
import com.controlresell.sdk.generated.models.ItemHistoryEntry
import com.controlresell.sdk.generated.models.ItemPriceEstimation
import com.controlresell.sdk.generated.models.ItemPriceSimulationRequest
import com.controlresell.sdk.generated.models.PlatformListing
import com.controlresell.sdk.generated.models.PlatformListingUpdateRequest
import com.controlresell.sdk.generated.models.UpdateListingsRequest
import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.command.SuspendingNoOpCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.*
import com.github.ajalt.clikt.parameters.types.boolean
import com.github.ajalt.clikt.parameters.types.long
import kotlin.math.roundToInt

internal class AnalyzeItem(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "analyze") {
    private val id by argument(help = "The item's identifier, a number.").long()
    private val information by option("--information", help = "What the AI should know about the item.")
    private val autoStyle by option("--auto-style", help = "Let the analysis choose one of your styles.").flag()
    private val language by option("--language", help = "The language the item is written in: de, en, es, fr, it, nl, pl or pt (default: the language of your account).")
    private val yes by option("--yes", "-y", help = "Analyze without asking for confirmation.").flag()
    private val write by WriteOptions()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Fill in an item from its photos with the AI analysis (title, description, brand, category, size, colors, condition...). It runs in the background: " +
            "read cr items analysis ITEM_ID until it is COMPLETED or FAILED. It counts as one of your plan's AI listings. Needs the items:write scope."
    override suspend fun run() {
        checkLanguage(language)
        confirm("Analyze item $id with the AI? It counts as one of your plan's AI listings.", yes)
        environment.sdk().use { client ->
            show(client.items.analyzeItem(id, write.key(), ItemAnalysisRequest(information = information, autoStyle = autoStyle.takeIf { it },
                language = language?.lowercase())), json) { analysis(it) }
        }
    }
}

internal class ItemAnalysisStatus(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "analysis") {
    private val id by argument(help = "The item's identifier, a number.").long()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Show where the latest AI analysis of an item stands: PENDING, COMPLETED, FAILED, or NONE. Needs the items:read scope."
    override suspend fun run() = environment.sdk().use { client -> show(client.items.getItemAnalysis(id), json) { analysis(it) } }
}

internal class CreateItemFromPhotos(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "create-from-photos") {
    private val photoIds by option("--photo-id", help = "A file of your library to use as a photo, in order (cr files upload or import). Repeat it for several.").multiple(required = true)
    private val information by option("--information", help = "What the AI should know about the item.")
    private val autoStyle by option("--auto-style", help = "Let the analysis choose one of your styles.").flag()
    private val language by option("--language", help = "The language the item is written in: de, en, es, fr, it, nl, pl or pt (default: the language of your account).")
    private val write by WriteOptions()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Create an item from photos and start its AI analysis: the answer is PENDING with the new item's identifier; read cr items analysis ITEM_ID until it is COMPLETED. Needs the items:write scope."
    override suspend fun run() {
        if (photoIds.any { it.isBlank() }) throw UsageError("--photo-id cannot be empty.")
        checkLanguage(language)
        environment.sdk().use { client ->
            show(client.items.createItemFromPhotos(write.key(), ItemFromPhotosRequest(photoIds = photoIds, information = information,
                autoStyle = autoStyle.takeIf { it }, language = language?.lowercase())), json) { analysis(it) }
        }
    }
}

internal class AiAnalysisSettingsGroup(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "ai-analysis-settings") {
    override fun help(context: Context) = "The seller's AI analysis settings (the app's Analyse IA)."
    init { subcommands(GetAiAnalysisSettings(environment), UpdateAiAnalysisSettings(environment)) }
}

private class GetAiAnalysisSettings(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "get") {
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Show the AI analysis settings."
    override suspend fun run() = environment.sdk().use { client -> show(client.items.getAiAnalysisSettings(), json) { analysisSettings(it) } }
}

private class UpdateAiAnalysisSettings(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "update") {
    private val instructions by option("--instructions", help = "Your own instructions to the AI that fills in an item from its photos (an empty string clears them).").required()
    private val examplesSource by option("--examples-source", help = "Where the AI takes its examples from: ITEMS (your recent items) or TEXT (the examples below).").required()
    private val titleExamples by option("--title-example", help = "An example of title, for TEXT. Repeat it for several.").multiple()
    private val descriptionExamples by option("--description-example", help = "An example of description, for TEXT. Repeat it for several.").multiple()
    private val leboncoinShortDescription by option("--leboncoin-short-description", help = "true: send a short AI description to Leboncoin when the item's tab has none of yours.").boolean()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Replace the AI analysis settings: send the whole settings, as cr items ai-analysis-settings get shows them. It analyses nothing and spends no AI credit. Needs the items:write scope."
    override suspend fun run() {
        if (examplesSource.uppercase() !in setOf("ITEMS", "TEXT")) throw UsageError("--examples-source must be ITEMS or TEXT.")
        environment.sdk().use { client ->
            show(client.items.updateAiAnalysisSettings(AiAnalysisSettingsUpdateRequest(instructions = instructions, examplesSource = examplesSource.uppercase(),
                titleExamples = titleExamples.takeIf { it.isNotEmpty() }, descriptionExamples = descriptionExamples.takeIf { it.isNotEmpty() },
                leboncoinShortDescription = leboncoinShortDescription)), json) { analysisSettings(it) }
        }
    }
}

private val ACTIONS = setOf("PUBLISH", "REPUBLISH", "UPDATE", "DELETE")

internal class CancelItemAction(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "cancel") {
    private val id by argument(help = "The item's identifier, a number.").long()
    private val action by option("--action", help = "The pending action to cancel: PUBLISH, REPUBLISH, UPDATE (a price drop or other change of the listings) or DELETE.").required()
    private val accounts by option("--account", help = "A marketplace account to cancel it on. Repeat it for several accounts.").multiple(required = true)
    private val write by WriteOptions()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Cancel the steps of one action still pending on the given accounts for an item. A step that already has its result is not canceled; nothing pending is not an error. Needs the items:write scope."
    override suspend fun run() {
        if (action.uppercase() !in ACTIONS) throw UsageError("--action must be one of ${ACTIONS.joinToString(", ")}.")
        if (accounts.any { it.isBlank() }) throw UsageError("--account cannot be empty.")
        if (accounts.toSet().size != accounts.size) throw UsageError("--account is given twice for the same account.")
        environment.sdk().use { client ->
            show(client.items.cancelItemAction(id, write.key(), CancelActionRequest(action = action.uppercase(), accountIds = accounts)), json) { canceled ->
                sheet("Item" to canceled.itemId.toString(), "Action" to canceled.action, "Accounts" to canceled.accountIds.joinToString(", "), "Canceled" to canceled.canceled.toString())
            }
        }
    }
}

internal class ItemHistory(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "history") {
    private val id by argument(help = "The item's identifier, a number.").long()
    private val paging by Paging()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "List what happened to an item, most recent first: each publication, republication, update, price change and deletion planned, done, failed or canceled. " +
            "Needs the items:read scope; the sale's lines also need orders:read."
    override suspend fun run() = environment.sdk().use { client ->
        printList(paging, json, fetch = { cursor, limit ->
            fetchPage(client.items.listItemHistory(id = id, limit = limit, cursor = cursor), { it.`data` }, { it.nextCursor }, json)
        }, render = { entries ->
            terminal.table(listOf("ID", "Type", "Platform", "Account", "Created", "Scheduled for", "Failure"), entries.map { entry: ItemHistoryEntry ->
                listOf(entry.id, entry.type, entry.platform, entry.accountId, date(entry.createdAt), date(entry.scheduledFor), entry.failure?.code ?: entry.cancelReason)
            }, empty = "No history.")
        })
    }
}

internal class DeleteItemListing(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "delete-listing") {
    private val id by argument(help = "The item's identifier, a number.").long()
    private val listingId by argument(help = "The listing's identifier, from cr items listings.")
    private val yes by option("--yes", "-y", help = "Delete without asking for confirmation.").flag()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Take one ONLINE listing of an item off its marketplace, the item kept in ControlResell. It runs on the account's browser: read its result with cr items listings (status DELETED). Needs the items:write scope."
    override suspend fun run() {
        confirm("Take listing $listingId of item $id off its marketplace?", yes)
        environment.sdk().use { client -> show(client.items.deleteItemListing(id, listingId), json) { scheduled(it) } }
    }
}

private val LISTING_PLATFORMS = listOf("EBAY", "ETSY", "SHOPIFY", "SUMUP", "VINTED", "VESTIAIRE", "LEBONCOIN")

internal class PlatformListingPrice(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "platform-listing") {
    private val id by argument(help = "The item's identifier, a number.").long()
    private val platform by argument(help = "The marketplace: EBAY, ETSY, SHOPIFY, SUMUP, VINTED, VESTIAIRE or LEBONCOIN.")
    private val price by option("--price", help = "The price on this marketplace as a decimal number from 0.01 to 30000, such as 12.50.").required()
    private val currency by option("--currency", help = "The currency of the price, the item's own (EUR by default; another one is refused).").default("EUR")
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Set the price of an item on one marketplace, on every account you have there: an account where the item is online gets its listing edited, " +
            "the others publish at it next time. Taking the price back to the item's own is not available from the CLI yet. Needs the items:write scope."
    override suspend fun run() {
        val money = parseMoney("--price", price, currency)
        if (money.amount.toDouble() !in 0.01..30000.0) throw UsageError("--price must be from 0.01 to 30000.")
        if (platform.uppercase() !in LISTING_PLATFORMS) throw UsageError("The marketplace must be one of ${LISTING_PLATFORMS.joinToString(", ")}.")
        environment.sdk().use { client ->
            show(client.items.updatePlatformListing(id, platform.uppercase(), PlatformListingUpdateRequest(price = money)), json) { listing: PlatformListing ->
                sheet("Platform" to listing.platform, "Price" to money(listing.price))
            }
        }
    }
}

internal class PriceEstimationGroup(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "price-estimation") {
    override fun help(context: Context) = "The suggested price of an item, as the app shows it under the listing price (predictions, not promises)."
    init { subcommands(GetPriceEstimation(environment), SimulatePriceEstimation(environment)) }
}

private class GetPriceEstimation(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "get") {
    private val id by argument(help = "The item's identifier, a number.").long()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Show the suggested price of an item and the chance of selling within 30 days. Changes nothing. Needs the items:read scope."
    override suspend fun run() = environment.sdk().use { client -> show(client.items.getItemPriceEstimation(id), json) { priceEstimation(it) } }
}

private class SimulatePriceEstimation(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "simulate") {
    private val id by argument(help = "The item's identifier, a number.").long()
    private val name by option("--name", help = "A name to simulate with.")
    private val description by option("--description", help = "A description to simulate with.")
    private val categoryId by option("--category-id", help = "A category's identifier.").long()
    private val brandId by option("--brand-id", help = "A brand's identifier.").long()
    private val sizeId by option("--size-id", help = "A size's identifier.").long()
    private val colorIds by option("--color-id", help = "A color's identifier. Repeat it for several.").long().multiple()
    private val state by option("--state", help = "The condition's identifier.").long()
    private val packageSizeId by option("--package-size-id", help = "The package size's identifier.").long()
    private val photoCount by option("--photo-count", help = "The number of photos.").long()
    private val estimatedPrice by option("--estimated-price", help = "The estimated price as a decimal number, such as 12.50.")
    private val purchasePrice by option("--purchase-price", help = "The purchase price as a decimal number, such as 12.50.")
    private val currency by option("--currency", help = "The currency of the prices (default EUR).").default("EUR")
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Show the suggested price of an item as if it had the values you give; what you leave out keeps its saved value. Nothing is saved on the item. Needs the items:read scope."
    override suspend fun run() {
        if (name != null && name!!.isBlank()) throw UsageError("--name cannot be empty.")
        if (photoCount != null && photoCount!! < 0) throw UsageError("--photo-count cannot be negative.")
        val request = ItemPriceSimulationRequest(name = name, description = description, categoryId = categoryId, brandId = brandId, sizeId = sizeId,
            colorIds = colorIds.takeIf { it.isNotEmpty() }, state = state, packageSizeId = packageSizeId, photoCount = photoCount,
            estimatedPrice = estimatedPrice?.let { parseMoney("--estimated-price", it, currency) },
            purchasePrice = purchasePrice?.let { parseMoney("--purchase-price", it, currency) })
        environment.sdk().use { client -> show(client.items.simulateItemPriceEstimation(id, request), json) { priceEstimation(it) } }
    }
}

internal class UpdateItemListings(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "update-listings") {
    private val id by argument(help = "The item's identifier, a number.").long()
    private val accounts by option("--account", help = "Only this marketplace account. Repeat it for several. Default: every account the item is online on.").multiple()
    private val includeText by option("--include-text", help = "Send the item's text even over a text a republication rewrote on Vinted (the only way to update the text of a Leboncoin listing).").flag()
    private val includePrice by option("--include-price", help = "Send your price, otherwise the listing keeps its price online (the only way to update the price of a Leboncoin listing).").flag()
    private val scheduledAt by option("--scheduled-at", help = "Run at this ISO-8601 instant with its offset (at most 30 days ahead), such as 2026-11-02T10:00:00Z. Default: now.")
    private val write by WriteOptions()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Send an item to its listings online: they are edited, not republished. Changing an item already does it about a minute later; use this to send it again. Needs the items:write scope."
    override suspend fun run() {
        if (accounts.any { it.isBlank() }) throw UsageError("--account cannot be empty.")
        if (accounts.toSet().size != accounts.size) throw UsageError("--account is given twice for the same account.")
        val at = scheduledAt?.let { parseInstant("--scheduled-at", it) }
        environment.sdk().use { client ->
            show(client.items.updateItemListings(id, write.key(), UpdateListingsRequest(accountIds = accounts.takeIf { it.isNotEmpty() },
                includeText = includeText.takeIf { it }, includePrice = includePrice.takeIf { it }, scheduledAt = at)), json) { scheduled(it) }
        }
    }
}

internal fun analysis(analysis: ItemAnalysis) = sheet(
    "Item" to analysis.itemId.toString(),
    "Status" to analysis.status,
    "Analysis" to analysis.analysisId,
    "Name" to analysis.item?.name,
)

internal fun analysisSettings(settings: AiAnalysisSettings) = sheet(
    "Instructions" to short(settings.instructions, 200),
    "Examples from" to settings.examplesSource,
    "Title examples" to settings.titleExamples.joinToString(" | "),
    "Description examples" to short(settings.descriptionExamples.joinToString(" | "), 200),
    "Leboncoin short description" to yesNo(settings.leboncoinShortDescription),
)

internal fun priceEstimation(result: ItemPriceEstimation): String {
    val estimation = result.estimation ?: return "Item ${result.itemId}: nothing to suggest right now."
    return sheet(
        "Item" to result.itemId.toString(),
        "Listing price" to money(estimation.listingPrice),
        "Probable net price" to money(estimation.netPrice),
        "Evaluated price" to money(estimation.evaluatedPrice),
        "Price range" to "${money(estimation.priceRange.min)} - ${money(estimation.priceRange.max)}",
        "From model" to yesNo(estimation.fromModel),
        "Sale within 30 days" to estimation.saleProbability30d?.let { "${(it * 100).roundToInt()} %" },
        "Median days to sell" to estimation.medianDays?.toString(),
        "Model version" to estimation.modelVersion,
    )
}
