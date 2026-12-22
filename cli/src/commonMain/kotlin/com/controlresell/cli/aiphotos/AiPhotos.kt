package com.controlresell.cli.aiphotos

import com.controlresell.cli.CliEnvironment
import com.controlresell.cli.output.*
import com.controlresell.sdk.generated.models.AiPhoto
import com.controlresell.sdk.generated.models.AiPhotoCreateRequest
import com.controlresell.sdk.generated.models.AiPhotoOffer
import com.controlresell.sdk.generated.models.AiRepublicationBackground
import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.command.SuspendingNoOpCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.*
import com.github.ajalt.clikt.parameters.types.long
import com.github.ajalt.mordant.terminal.Terminal

internal class AiPhotos(environment: CliEnvironment) : SuspendingNoOpCliktCommand(name = "ai-photos") {
    override fun help(context: Context) = "The AI photos of the seller's items (the app's Photos IA): one of an item's photos redone by AI, paid with AI credits."
    init {
        subcommands(ListAiPhotos(environment), GetAiPhoto(environment), CreateAiPhoto(environment), KeepAiPhoto(environment), DiscardAiPhoto(environment),
            AiPhotoOfferCommand(environment), RepublicationBackgrounds(environment))
    }
}

private class ListAiPhotos(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "list") {
    private val item by option("--item", help = "The item's identifier, a number.").long().required()
    private val paging by Paging()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "List the AI photos asked for an item, newest first (its 200 newest at most). Needs the items:read scope."
    override suspend fun run() = environment.sdk().use { client ->
        printList(paging, json, fetch = { cursor, limit ->
            fetchPage(client.aiPhotos.listAiPhotos(itemId = item, limit = limit, cursor = cursor), { it.`data` }, { it.nextCursor }, json)
        }, render = { photos ->
            terminal.table(listOf("ID", "Item", "Type", "Status", "Credits", "Created"), photos.map {
                listOf(it.id, it.itemId?.toString(), it.type, it.status, it.credits.toString(), date(it.createdAt))
            }, empty = "No AI photos.")
        })
    }
}

private class GetAiPhoto(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "get") {
    private val id by argument(help = "The AI photo's identifier.")
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Show one AI photo and where it stands: read it again until it is DELIVERED or FAILED. Needs the items:read scope."
    override suspend fun run() = environment.sdk().use { client -> show(client.aiPhotos.getAiPhoto(id), json) { aiPhoto(it) } }
}

private class CreateAiPhoto(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "create") {
    private val item by option("--item", help = "The item's identifier, a number.").long().required()
    private val source by option("--source-file", help = "The identifier of one of the item's photos (a file of your library).").required()
    private val type by option("--type", help = "The type of AI photo; cr ai-photos offer lists them with their price.").required()
    private val instructions by option("--instructions", help = "What the AI should do, in your own words.")
    private val background by option("--background-id", help = "The background to set the photo on.")
    private val requestId by option("--request-id", help = "A UUID that groups the photos asked together.")
    private val yes by option("--yes", "-y", help = "Ask without asking for confirmation.").flag()
    private val write by WriteOptions()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Ask for an AI photo of one of an item's photos. Its credits are debited now and the photo is made in the background: " +
            "read it with cr ai-photos get ID until it is DELIVERED, then keep or discard it. Needs the items:write scope."
    override suspend fun run() {
        if (source.isBlank()) throw UsageError("--source-file cannot be empty.")
        if (type.isBlank()) throw UsageError("--type cannot be empty.")
        confirm("Ask for an AI photo of item $item? Its AI credits are debited now.", yes)
        environment.sdk().use { client ->
            show(client.aiPhotos.createAiPhoto(write.key(), AiPhotoCreateRequest(itemId = item, sourceFileId = source, type = type,
                instructions = instructions, backgroundId = background, requestId = requestId)), json) { aiPhoto(it) }
        }
    }
}

private class KeepAiPhoto(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "keep") {
    private val id by argument(help = "The AI photo's identifier.")
    private val write by WriteOptions()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) =
        "Keep a DELIVERED AI photo: it becomes the item's first photo and reaches the listings with the next publication or update. Needs the items:write scope."
    override suspend fun run() = environment.sdk().use { client -> show(client.aiPhotos.keepAiPhoto(id, write.key()), json) { aiPhoto(it) } }
}

private class DiscardAiPhoto(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "discard") {
    private val id by argument(help = "The AI photo's identifier.")
    private val write by WriteOptions()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Set a DELIVERED AI photo aside: the item is unchanged and the credits stay spent. Needs the items:write scope."
    override suspend fun run() = environment.sdk().use { client -> show(client.aiPhotos.discardAiPhoto(id, write.key()), json) { aiPhoto(it) } }
}

private class AiPhotoOfferCommand(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "offer") {
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "Show the AI photo types, the AI credits each costs, and whether you accepted that your photos are processed by our AI partners. Needs the items:read scope."
    override suspend fun run() = environment.sdk().use { client -> show(client.aiPhotos.getAiPhotoOffer(), json) { offer(it, terminal) } }
}

private class RepublicationBackgrounds(private val environment: CliEnvironment) : SuspendingCliktCommand(name = "republication-backgrounds") {
    private val paging by Paging()
    private val json by option("--json", help = "Print the API's JSON response.").flag()
    override fun help(context: Context) = "List the backgrounds the AI republication draws the photos' new backgrounds from. Needs the items:read scope."
    override suspend fun run() = environment.sdk().use { client ->
        printList(paging, json, fetch = { cursor, limit ->
            fetchPage(client.aiPhotos.listAiRepublicationBackgrounds(limit = limit, cursor = cursor), { it.`data` }, { it.nextCursor }, json)
        }, render = { backgrounds ->
            terminal.table(listOf("ID", "Name", "Category", "Image"), backgrounds.map { background: AiRepublicationBackground ->
                listOf(background.id, short(background.name), background.category, background.imageUrl)
            }, empty = "No backgrounds.")
        })
    }
}

internal fun aiPhoto(photo: AiPhoto) = sheet(
    "ID" to photo.id,
    "Item" to photo.itemId?.toString(),
    "Type" to photo.type,
    "Status" to photo.status,
    "Credits" to photo.credits.toString(),
    "Source file" to photo.sourceFileId,
    "Instructions" to short(photo.instructions, 200),
    "Background" to photo.backgroundId,
    "AI generated" to yesNo(photo.aiGenerated),
    "Condition checked" to yesNo(photo.conditionChecked),
    "Failure" to photo.failureReason,
    "Photo" to photo.photo?.let { "${it.id} ${it.url}" },
    "Created" to date(photo.createdAt),
    "Closed" to date(photo.closedAt),
)

internal fun offer(offer: AiPhotoOffer, terminal: Terminal): String {
    val table = terminal.table(listOf("Type", "Credits", "AI generated", "Worn", "Available"), offer.types.map {
        listOf(it.type, it.credits.toString(), yesNo(it.aiGenerated), yesNo(it.worn), yesNo(it.available))
    }, empty = "No AI photo type.")
    return "$table\n\nProcessing of your photos accepted: ${yesNo(offer.consentGiven)}"
}
