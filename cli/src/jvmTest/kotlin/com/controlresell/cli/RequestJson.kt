package com.controlresell.cli

import io.ktor.client.request.HttpRequestData
import io.ktor.http.content.TextContent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** The JSON body a command sent. */
internal fun HttpRequestData.sentJson(): JsonObject = Json.parseToJsonElement((body as TextContent).text).jsonObject
