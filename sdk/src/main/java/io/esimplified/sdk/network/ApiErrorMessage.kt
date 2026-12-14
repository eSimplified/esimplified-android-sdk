package io.esimplified.sdk.network

import io.esimplified.sdk.model.ApiErrorResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.ResponseBody
import retrofit2.HttpException

internal object ApiErrorMessage {

    const val FALLBACK = "Unknown error"

    private val unlabelledKeys = setOf("non_field_errors", "errors", "error", "detail", "message")

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    // region Parsing
    fun parse(body: String?): String = parseOrNull(body) ?: FALLBACK

    fun body(error: HttpException): String? = body(error.response()?.errorBody())

    fun body(body: ResponseBody?): String? =
        runCatching { body?.takeUnless { it.isHtml() }?.string() }.getOrNull()

    fun parseOrNull(error: HttpException): String? = parseOrNull(body(error))

    fun code(body: String?): String? {
        if (body == null) return null
        return runCatching { json.decodeFromString<ApiErrorResponse>(body).code }
            .getOrNull()
            ?.trim()
            ?.ifEmpty { null }
    }

    fun parseOrNull(body: String?): String? {
        if (body == null) return null

        decodeApiErrorResponse(body)?.let { return it }

        val element = runCatching { json.parseToJsonElement(body) }.getOrNull()
        if (element != null && element !is JsonPrimitive) {
            return flatten(element, null).joinToString("\n").ifEmpty { null }
        }

        return body.trim().takeUnless { it.isEmpty() || it.startsWith("<") }
    }
    // endregion

    // region Internals
    private fun ResponseBody.isHtml(): Boolean = contentType()?.subtype.equals("html", ignoreCase = true)

    private fun decodeApiErrorResponse(body: String): String? = runCatching {
        val decoded = json.decodeFromString<ApiErrorResponse>(body)
        decoded.message ?: decoded.detail ?: decoded.error
    }.getOrNull()

    private fun flatten(element: JsonElement, key: String?): List<String> = when (element) {
        is JsonPrimitive -> flattenPrimitive(element, key)
        is JsonArray -> element.flatMap { flatten(it, key) }
        is JsonObject -> element.entries
            .sortedBy { it.key }
            .flatMap { flatten(it.value, it.key) }
    }

    private fun flattenPrimitive(primitive: JsonPrimitive, key: String?): List<String> {
        if (!primitive.isString) return emptyList()
        val value = primitive.content
        if (key == null || key in unlabelledKeys) return listOf(value)
        return listOf("${humanize(key)}: $value")
    }

    private fun humanize(key: String): String =
        key.replace("_", " ").replaceFirstChar { it.uppercase() }
    // endregion
}
