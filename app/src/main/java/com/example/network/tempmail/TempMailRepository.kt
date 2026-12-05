package com.example.network.tempmail

import com.example.network.HttpInspectorStore
import com.example.network.LiveApiInspectorInterceptor
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class TempMailPollOutcome(
  val notModified: Boolean = false,
  val messages: List<TempMailMessage> = emptyList(),
  val newEtag: String? = null,
)

class TempMailException(
  message: String,
  val statusCode: Int? = null,
  val isAuthExpired: Boolean = false,
) : RuntimeException(message)

/**
 * Multi-provider Temp Mail & OTP client supporting:
 * - Mode A: Random (`mob2.temp-mail.org`, JWT + User-Agent: 3.49)
 * - Mode B: Popular / Virtual Gmail Dot-Trick (`mail-server-2.1timetech.com`, MD5 + obfuscated params + ETag)
 * - Mode C: Custom Domain (`api.internal.temp-mail.io`, domains + /api/v3/email messages + ETag)
 */
class TempMailRepository(
  inspectorStore: HttpInspectorStore,
) {
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    isLenient = true
  }

  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

  // Isolated OkHttpClient without Muse cookie jar or Muse User-Agent interceptor
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .addNetworkInterceptor(LiveApiInspectorInterceptor(inspectorStore))
      .followRedirects(true)
      .followSslRedirects(true)
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .writeTimeout(20, TimeUnit.SECONDS)
      .build()

  suspend fun createRandomMailbox(): TempMailAccount =
    withContext(Dispatchers.IO) {
      val req =
        Request.Builder()
          .url("$MOB2_BASE/mailbox")
          .post("{}".toRequestBody(jsonMediaType))
          .header("Accept", "application/json")
          .header("User-Agent", MOB2_USER_AGENT)
          .build()

      httpClient.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw TempMailException("Failed creating random mailbox (HTTP ${resp.code}): ${raw.take(200)}", resp.code)
        }
        val obj = json.parseToJsonElement(raw).jsonObject
        val mailbox = obj.str("mailbox")
          ?: throw TempMailException("Random mailbox missing 'mailbox' in response")
        val token = obj.str("token")
          ?: throw TempMailException("Random mailbox missing JWT 'token' in response")

        val now = System.currentTimeMillis()
        TempMailAccount(
          email = mailbox,
          provider = TempMailProviderType.RANDOM,
          jwtToken = token,
          createdAtMs = now,
          expiresAtMs = now + 2 * 24 * 60 * 60_000L, // 2-day expiry notice
        )
      }
    }

  suspend fun fetchAvailableDomains(): List<TempMailDomain> =
    withContext(Dispatchers.IO) {
      val req =
        Request.Builder()
          .url("$DOMAIN_BASE/api/v4/domains")
          .get()
          .header("Accept", "application/json, text/plain, */*")
          .build()

      httpClient.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw TempMailException("Failed loading custom domains (HTTP ${resp.code}): ${raw.take(180)}", resp.code)
        }
        val parsed = json.parseToJsonElement(raw)
        val arr =
          when (parsed) {
            is JsonArray -> parsed
            is JsonObject -> parsed["domains"]?.jsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
          }
        arr.mapNotNull { el ->
          val d = el as? JsonObject ?: return@mapNotNull null
          val name = d.str("name") ?: return@mapNotNull null
          TempMailDomain(
            name = name.trim(),
            type = d.str("type") ?: "public",
            forwardAvailable = d["forward_available"]?.jsonPrimitive?.booleanOrNull == true,
            forwardMaxSeconds = d["forward_max_seconds"]?.jsonPrimitive?.longOrNull ?: 0L,
          )
        }
      }
    }

  suspend fun createCustomDomainMailbox(username: String, domain: String): TempMailAccount =
    withContext(Dispatchers.IO) {
      val cleanUser = username.trim().lowercase().replace(Regex("""[^a-z0-9._\-]"""), "")
      val cleanDomain = domain.trim().lowercase().removePrefix("@")
      if (cleanUser.isBlank() || cleanDomain.isBlank()) {
        throw TempMailException("Enter a valid username and domain.")
      }
      val email = "$cleanUser@$cleanDomain"

      // Attempt v3 mailbox registration; if API accepts direct polling on custom address, tolerate 4xx gracefully
      runCatching {
        val payload = """{"name":${quoteJson(cleanUser)},"domain":${quoteJson(cleanDomain)}}"""
        val req =
          Request.Builder()
            .url("$DOMAIN_BASE/api/v3/email/new")
            .post(payload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json, text/plain, */*")
            .header("Content-Type", "application/json")
            .build()
        httpClient.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (resp.isSuccessful && body.isNotBlank()) {
            val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            val createdEmail = obj?.str("email")
            if (!createdEmail.isNullOrBlank()) {
              return@withContext TempMailAccount(
                email = createdEmail,
                provider = TempMailProviderType.DOMAIN,
                jwtToken = obj.str("token"),
                createdAtMs = System.currentTimeMillis(),
              )
            }
          }
        }
      }

      TempMailAccount(
        email = email,
        provider = TempMailProviderType.DOMAIN,
        createdAtMs = System.currentTimeMillis(),
      )
    }

  suspend fun pollMessages(account: TempMailAccount): TempMailPollOutcome =
    withContext(Dispatchers.IO) {
      when (account.provider) {
        TempMailProviderType.RANDOM -> pollRandomMessages(account)
        TempMailProviderType.POPULAR -> pollPopularMessages(account)
        TempMailProviderType.DOMAIN -> pollDomainMessages(account)
      }
    }

  private fun pollRandomMessages(account: TempMailAccount): TempMailPollOutcome {
    val token = account.jwtToken?.takeIf { it.isNotBlank() }
      ?: throw TempMailException("Missing JWT token for ${account.email}", isAuthExpired = true)

    val builder =
      Request.Builder()
        .url("$MOB2_BASE/messages")
        .get()
        .header("Accept", "application/json")
        .header("User-Agent", MOB2_USER_AGENT)
        .header("Authorization", token)
    if (!account.etag.isNullOrBlank()) {
      builder.header("If-None-Match", account.etag)
    }

    return httpClient.newCall(builder.build()).execute().use { resp ->
      if (resp.code == 304) {
        return@use TempMailPollOutcome(notModified = true, newEtag = resp.header("ETag") ?: account.etag)
      }
      val raw = resp.body?.string().orEmpty()
      if (resp.code == 401 || resp.code == 403) {
        throw TempMailException("Random mailbox token expired (HTTP ${resp.code}). Create a new random address.", resp.code, isAuthExpired = true)
      }
      if (!resp.isSuccessful) {
        throw TempMailException("Inbox poll failed (HTTP ${resp.code}): ${raw.take(180)}", resp.code)
      }
      val newEtag = resp.header("ETag") ?: resp.header("etag")
      val list = parseMessagesFromJson(raw, account.email)
      TempMailPollOutcome(notModified = false, messages = list, newEtag = newEtag)
    }
  }

  suspend fun fetchRandomFullMessage(account: TempMailAccount, messageId: String): TempMailMessage? =
    withContext(Dispatchers.IO) {
      val token = account.jwtToken?.takeIf { it.isNotBlank() } ?: return@withContext null
      val encId = URLEncoder.encode(messageId, "UTF-8")
      val req =
        Request.Builder()
          .url("$MOB2_BASE/messages/$encId")
          .get()
          .header("Accept", "application/json")
          .header("User-Agent", MOB2_USER_AGENT)
          .header("Authorization", token)
          .build()

      httpClient.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful || raw.isBlank()) return@use null
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return@use null
        parseSingleMessageObject(obj, account.email, forceFullBodyLoaded = true)
      }
    }

  private fun pollPopularMessages(account: TempMailAccount): TempMailPollOutcome {
    val hash = TempMailCryptoAndOtp.popularEmailHash(account.email)
    val obfuscated = TempMailCryptoAndOtp.encodePopularParams(account.email)
    val encParams = URLEncoder.encode(obfuscated, "UTF-8")
    val url = "$POPULAR_BASE/api/email/$hash/messages?params=$encParams"

    val builder =
      Request.Builder()
        .url(url)
        .get()
        .header("Accept", "application/json")
    if (!account.etag.isNullOrBlank()) {
      builder.header("If-None-Match", account.etag)
    }

    return httpClient.newCall(builder.build()).execute().use { resp ->
      if (resp.code == 304) {
        return@use TempMailPollOutcome(notModified = true, newEtag = resp.header("ETag") ?: account.etag)
      }
      val raw = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        throw TempMailException("Popular inbox poll failed (HTTP ${resp.code}): ${raw.take(180)}", resp.code)
      }
      val newEtag = resp.header("ETag") ?: resp.header("etag")
      val list = parseMessagesFromJson(raw, account.email)
      TempMailPollOutcome(notModified = false, messages = list, newEtag = newEtag)
    }
  }

  private fun pollDomainMessages(account: TempMailAccount): TempMailPollOutcome {
    val encEmail = URLEncoder.encode(account.email, "UTF-8")
    val url = "$DOMAIN_BASE/api/v3/email/$encEmail/messages"

    val builder =
      Request.Builder()
        .url(url)
        .get()
        .header("Accept", "application/json, text/plain, */*")
    if (!account.etag.isNullOrBlank()) {
      builder.header("If-None-Match", account.etag)
    }

    return httpClient.newCall(builder.build()).execute().use { resp ->
      if (resp.code == 304) {
        return@use TempMailPollOutcome(notModified = true, newEtag = resp.header("ETag") ?: account.etag)
      }
      val raw = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        throw TempMailException("Domain inbox poll failed (HTTP ${resp.code}): ${raw.take(180)}", resp.code)
      }
      val newEtag = resp.header("ETag") ?: resp.header("etag")
      val list = parseMessagesFromJson(raw, account.email)
      TempMailPollOutcome(notModified = false, messages = list, newEtag = newEtag)
    }
  }

  internal fun parseMessagesFromJson(raw: String, mailboxEmail: String): List<TempMailMessage> {
    if (raw.isBlank()) return emptyList()
    val element: JsonElement = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return emptyList()
    val arr: JsonArray =
      when (element) {
        is JsonArray -> element
        is JsonObject -> {
          element["messages"]?.let { runCatching { it.jsonArray }.getOrNull() }
            ?: element["data"]?.let { runCatching { it.jsonArray }.getOrNull() }
            ?: element["emails"]?.let { runCatching { it.jsonArray }.getOrNull() }
            ?: JsonArray(emptyList())
        }
        else -> JsonArray(emptyList())
      }
    return arr.mapNotNull { el ->
      val obj = el as? JsonObject ?: return@mapNotNull null
      parseSingleMessageObject(obj, mailboxEmail, forceFullBodyLoaded = false)
    }.sortedByDescending { it.receivedAtEpochSec }
  }

  private fun parseSingleMessageObject(
    obj: JsonObject,
    mailboxEmail: String,
    forceFullBodyLoaded: Boolean,
  ): TempMailMessage? {
    val id = obj.str("_id", "id", "message_id", "uuid") ?: return null
    val rawFrom = obj.str("from", "sender", "from_address", "mail_from") ?: "Unknown Sender"
    val (parsedName, parsedEmail) = TempMailCryptoAndOtp.parseSenderAddress(rawFrom)
    val subject = obj.str("subject", "title") ?: "(No subject)"
    val preview = obj.str("bodyPreview", "body_preview", "preview", "snippet") ?: ""
    val bodyHtml = obj.str("bodyHtml", "body_html", "html") ?: ""
    val bodyText = obj.str("bodyText", "body_text", "body", "text") ?: ""

    val attachmentsList =
      (obj["attachments"] as? JsonArray)?.mapNotNull { aEl ->
        val a = aEl as? JsonObject ?: return@mapNotNull null
        TempMailAttachment(
          id = a.str("id", "_id") ?: "",
          filename = a.str("filename", "name") ?: "attachment",
          size = a["size"]?.jsonPrimitive?.longOrNull ?: 0L,
          contentType = a.str("contentType", "content_type", "mime_type") ?: "",
        )
      }.orEmpty()

    val attachmentsCount =
      obj["attachmentsCount"]?.jsonPrimitive?.intOrNull
        ?: obj["attachments_count"]?.jsonPrimitive?.intOrNull
        ?: attachmentsList.size

    val receivedSec =
      obj["receivedAt"]?.jsonPrimitive?.longOrNull
        ?: obj["received_at"]?.jsonPrimitive?.longOrNull
        ?: parseIsoEpochSec(obj.str("createdAt", "created_at", "date", "timestamp"))
        ?: (System.currentTimeMillis() / 1000L)

    val normalizedEpochSec = if (receivedSec > 10_000_000_000L) receivedSec / 1000L else receivedSec

    val effectivePreview =
      preview.ifBlank {
        TempMailCryptoAndOtp.stripHtmlToPlainText(bodyHtml).ifBlank { bodyText }
      }.trim()

    val otp = TempMailCryptoAndOtp.extractOtpCode(
      subject = subject,
      bodyPreview = effectivePreview,
      bodyHtml = bodyHtml,
      bodyText = bodyText,
    )

    val hasFullBody = forceFullBodyLoaded || bodyHtml.isNotBlank() || bodyText.isNotBlank()

    return TempMailMessage(
      id = id,
      mailboxEmail = mailboxEmail,
      fromName = parsedName,
      fromEmail = parsedEmail,
      subject = subject,
      bodyPreview = effectivePreview,
      bodyHtml = bodyHtml,
      bodyText = bodyText,
      receivedAtEpochSec = normalizedEpochSec,
      attachmentsCount = attachmentsCount,
      attachments = attachmentsList,
      extractedOtp = otp,
      isFullBodyLoaded = hasFullBody,
    )
  }

  private fun parseIsoEpochSec(raw: String?): Long? {
    if (raw.isNullOrBlank()) return null
    raw.toLongOrNull()?.let { return if (it > 10_000_000_000L) it / 1000L else it }
    val patterns = listOf(
      "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
      "yyyy-MM-dd'T'HH:mm:ss'Z'",
      "yyyy-MM-dd HH:mm:ss",
    )
    for (p in patterns) {
      val parsed =
        runCatching {
          SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(raw)?.time
        }.getOrNull()
      if (parsed != null) return parsed / 1000L
    }
    return null
  }

  private fun JsonObject.str(vararg keys: String): String? {
    for (k in keys) {
      val el = this[k] ?: continue
      val v = runCatching { el.jsonPrimitive.contentOrNull }.getOrNull()
      if (!v.isNullOrBlank()) return v
    }
    return null
  }

  private fun quoteJson(value: String): String =
    buildString {
      append('"')
      for (c in value) {
        when (c) {
          '"' -> append("\\\"")
          '\\' -> append("\\\\")
          else -> append(c)
        }
      }
      append('"')
    }

  companion object {
    private const val MOB2_BASE = "https://mob2.temp-mail.org"
    private const val MOB2_USER_AGENT = "3.49"
    private const val POPULAR_BASE = "https://mail-server-2.1timetech.com"
    private const val DOMAIN_BASE = "https://api.internal.temp-mail.io"
  }
}
