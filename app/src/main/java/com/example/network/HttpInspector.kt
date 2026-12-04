package com.example.network

import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okio.Buffer

data class InspectorHeader(
  val name: String,
  val value: String,
)

data class HttpInspectorEntry(
  val id: String = UUID.randomUUID().toString(),
  val sequence: Int,
  val timestampMs: Long = System.currentTimeMillis(),
  val method: String,
  val url: String,
  val host: String,
  val path: String,
  val statusCode: Int?,
  val statusMessage: String,
  val durationMs: Long,
  val requestHeaders: List<InspectorHeader>,
  val requestBody: String?,
  val responseHeaders: List<InspectorHeader>,
  val responseBody: String?,
  val errorMessage: String? = null,
) {
  val isError: Boolean
    get() = errorMessage != null || (statusCode != null && statusCode >= 400)

  val isRedirect: Boolean
    get() = statusCode != null && statusCode in 300..399
}

class HttpInspectorStore {
  private val _entries = MutableStateFlow<List<HttpInspectorEntry>>(emptyList())
  val entries: StateFlow<List<HttpInspectorEntry>> = _entries.asStateFlow()

  private var nextSequence = 1

  fun record(entryBuilder: (Int) -> HttpInspectorEntry) {
    synchronized(this) {
      val seq = nextSequence++
      val entry = entryBuilder(seq)
      _entries.update { current -> (listOf(entry) + current).take(200) }
    }
  }

  fun clear() {
    synchronized(this) {
      nextSequence = 1
      _entries.value = emptyList()
    }
  }
}

class LiveApiInspectorInterceptor(
  private val store: HttpInspectorStore,
) : Interceptor {

  private val prettyJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    isLenient = true
  }

  override fun intercept(chain: Interceptor.Chain): Response {
    val request = chain.request()
    val startNs = System.nanoTime()

    val requestHeaders =
      (0 until request.headers.size).map { i ->
        InspectorHeader(request.headers.name(i), request.headers.value(i))
      }
    val requestBodyText = extractRequestBody(request)

    val response: Response
    try {
      response = chain.proceed(request)
    } catch (ioe: IOException) {
      val durationMs = (System.nanoTime() - startNs) / 1_000_000L
      store.record { seq ->
        HttpInspectorEntry(
          sequence = seq,
          method = request.method,
          url = request.url.toString(),
          host = request.url.host,
          path = request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: ""),
          statusCode = null,
          statusMessage = ioe.javaClass.simpleName,
          durationMs = durationMs,
          requestHeaders = requestHeaders,
          requestBody = formatBodyIfJson(requestBodyText),
          responseHeaders = emptyList(),
          responseBody = null,
          errorMessage = ioe.message ?: ioe.toString(),
        )
      }
      throw ioe
    }

    val durationMs = (System.nanoTime() - startNs) / 1_000_000L
    val responseHeaders =
      (0 until response.headers.size).map { i ->
        InspectorHeader(response.headers.name(i), response.headers.value(i))
      }

    val isWebSocketUpgrade =
      response.code == 101 || request.header("Upgrade").equals("websocket", ignoreCase = true)
    val rawBodyText = if (isWebSocketUpgrade) null else extractResponseBody(response)
    val formattedResponseBody = formatBodyIfJson(rawBodyText)

    store.record { seq ->
      HttpInspectorEntry(
        sequence = seq,
        method = request.method,
        url = request.url.toString(),
        host = request.url.host,
        path = request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: ""),
        statusCode = response.code,
        statusMessage = response.message.ifBlank { httpStatusReason(response.code) },
        durationMs = durationMs,
        requestHeaders = requestHeaders,
        requestBody = formatBodyIfJson(requestBodyText),
        responseHeaders = responseHeaders,
        responseBody = formattedResponseBody,
        errorMessage = if (response.code >= 400) "HTTP ${response.code}" else null,
      )
    }

    return response
  }

  private fun extractRequestBody(request: Request): String? {
    val body = request.body ?: return null
    return runCatching {
        val buffer = Buffer()
        body.writeTo(buffer)
        val content = buffer.readUtf8()
        content.ifBlank { null }
      }
      .getOrNull()
  }

  private fun extractResponseBody(response: Response): String? {
    val body = response.body ?: return null
    val contentType = body.contentType()?.toString()?.lowercase().orEmpty()
    if (
      contentType.contains("image/") ||
        contentType.contains("video/") ||
        contentType.contains("audio/") ||
        contentType.contains("octet-stream")
    ) {
      return "<binary body: $contentType>"
    }

    return runCatching {
        val peeked = response.peekBody(MAX_INSPECTOR_BYTES)
        val rawBytes = peeked.bytes()
        if (rawBytes.isEmpty()) return null

        val isGzip = response.header("Content-Encoding").equals("gzip", ignoreCase = true)
        val decodedBytes =
          if (isGzip) {
            runCatching {
                GZIPInputStream(ByteArrayInputStream(rawBytes)).use { gzip ->
                  gzip.readBytes()
                }
              }
              .getOrElse { rawBytes }
          } else {
            rawBytes
          }

        val text = decodedBytes.toString(Charsets.UTF_8)
        if (text.length > MAX_DISPLAY_CHARS) {
          text.take(MAX_DISPLAY_CHARS) +
            "\n\n... [truncated ${text.length - MAX_DISPLAY_CHARS} chars]"
        } else {
          text
        }
      }
      .getOrNull()
  }

  private fun formatBodyIfJson(raw: String?): String? {
    if (raw.isNullOrBlank()) return raw
    val trimmed = raw.trim()
    if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
      return raw
    }
    return runCatching {
        val element = prettyJson.parseToJsonElement(trimmed)
        prettyJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), element)
      }
      .getOrElse { raw }
  }

  private fun httpStatusReason(code: Int): String =
    when (code) {
      200 -> "OK"
      201 -> "Created"
      204 -> "No Content"
      302 -> "Found"
      303 -> "See Other"
      307 -> "Temporary Redirect"
      400 -> "Bad Request"
      401 -> "Unauthorized"
      403 -> "Forbidden"
      404 -> "Not Found"
      429 -> "Too Many Requests"
      500 -> "Internal Server Error"
      else -> "Status $code"
    }

  companion object {
    private const val MAX_INSPECTOR_BYTES = 128L * 1024L
    private const val MAX_DISPLAY_CHARS = 12_000
  }
}
