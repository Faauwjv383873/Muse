package com.example.network.hatch

import com.example.network.MuseAuthRepository
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class HatchVmBootstrap(
  val vmId: String,
  val gatewayUrl: String,
  val authToken: String,
  val notaryToken: String?,
  val accessToken: String?,
  val locale: String,
) {
  fun websocketUrl(): String {
    val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
    val sb = StringBuilder("wss://hatch.metaaivm.com/v1/noise?")
    sb.append("vm_id=").append(enc(vmId))
    sb.append("&auth_token=").append(enc(authToken))
    sb.append("&app_id=hatch-web")
    sb.append("&app_version=2")
    sb.append("&request_id=").append(enc(UUID.randomUUID().toString()))
    if (!notaryToken.isNullOrBlank()) {
      sb.append("&notary_token=").append(enc(notaryToken))
    }
    return sb.toString()
  }
}

class HatchBootstrapException(
  message: String,
  val isGeoGatedOrWaitlist: Boolean = false,
  val isVmStarting: Boolean = false,
) : RuntimeException(message)

/**
 * Discovers the user's personal Hatch VM on muse.ai and acquires the short-lived EdDSA admission
 * JWT + notary attestation token required to open the Noise XX WebSocket tunnel.
 */
class HatchBootstrap(
  private val authRepository: MuseAuthRepository,
) {
  private val client = authRepository.httpClient
  private val json: Json = authRepository.jsonCodec
  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

  @Volatile
  private var cachedVmMeta: CachedVmMeta? = null

  @Volatile
  private var hasSentSetupProbe: Boolean = false

  private data class CachedVmMeta(
    val vmId: String,
    val gatewayUrl: String,
    val locale: String,
    val cachedAtMs: Long,
  )

  fun clearCache() {
    cachedVmMeta = null
    hasSentSetupProbe = false
  }

  suspend fun bootstrap(wakeFirst: Boolean = true, bypassCache: Boolean = false): HatchVmBootstrap =
    withContext(Dispatchers.IO) {
      val cached = cachedVmMeta?.takeIf { !bypassCache && System.currentTimeMillis() - it.cachedAtMs < 5 * 60_000L }
      if (cached != null) {
        val tokenResult = runCatching { fetchHatchToken(cached.gatewayUrl, cached.vmId, null) }.getOrNull()
        val quickAuthToken = tokenResult?.first
        if (!quickAuthToken.isNullOrBlank()) {
          val quickNotary = tokenResult.second ?: fetchNotaryToken(cached.vmId, null)
          return@withContext HatchVmBootstrap(
            vmId = cached.vmId,
            gatewayUrl = cached.gatewayUrl,
            authToken = quickAuthToken,
            notaryToken = quickNotary,
            accessToken = null,
            locale = cached.locale,
          )
        }
      }

      // Parallelize auth/check and /api/session?vm_state=live so cold start is 2x faster
      val (accessToken, sessionObj) =
        coroutineScope {
          val tokenDef = async { fetchAccessTokenOrThrowIfWaitlisted(runSaveAccount = authRepository.getViewerId().isNullOrBlank()) }
          val sessDef = async { getSessionJson() }
          tokenDef.await() to sessDef.await()
        }

      var vmId: String? = null
      var gatewayUrl: String? = null
      var initialAuthToken: String? = null
      var initialNotaryToken: String? = null
      var locale = Locale.getDefault().toLanguageTag().ifBlank { "en-US" }
      var sessionUnavailableReason: String? = null

      val sessionStatus = sessionObj?.str("status")
      if (sessionObj != null) {
        vmId = sessionObj.str("vm_id") ?: sessionObj.str("vmName")
        gatewayUrl = sessionObj.str("endpoint_url") ?: sessionObj.str("gateway_url") ?: sessionObj.str("gatewayUrl")
        if (vmId.isNullOrBlank() || sessionStatus == "none" || sessionStatus == "unavailable") {
          val leaseObj = leaseStandardVm(accessToken)
          if (leaseObj != null) {
            vmId = leaseObj.str("vmName") ?: leaseObj.str("vm_id")
            gatewayUrl = leaseObj.str("endpoint_url") ?: leaseObj.str("gatewayUrl") ?: leaseObj.str("gateway_url")
          }
        }
        if (vmId.isNullOrBlank() && sessionObj.str("status") == "unavailable") {
          val issue = sessionObj["vm_resolution_issue"]?.let {
            runCatching { it.jsonObject.str("kind") }.getOrNull()
          }
          sessionUnavailableReason = issue ?: "unavailable"
        }
      } else {
        val leaseObj = leaseStandardVm(accessToken)
        if (leaseObj != null) {
          vmId = leaseObj.str("vmName") ?: leaseObj.str("vm_id")
          gatewayUrl = leaseObj.str("endpoint_url") ?: leaseObj.str("gatewayUrl") ?: leaseObj.str("gateway_url")
        }
      }

      // Only scrape heavy home HTML if /api/session and lease-vm did not provide VM identity
      if (vmId.isNullOrBlank() || gatewayUrl.isNullOrBlank()) {
        val htmlBootstrap = scrapeHomeHtml()
        if (htmlBootstrap != null) {
          if (htmlBootstrap.isGeoGated) {
            throw HatchBootstrapException(
              "Muse VM access is geo-gated or on waitlist for this IP region. Connect US/CA VPN and retry.",
              isGeoGatedOrWaitlist = true,
            )
          }
          vmId = vmId?.takeIf { it.isNotBlank() } ?: htmlBootstrap.vmName
          gatewayUrl = gatewayUrl?.takeIf { it.isNotBlank() } ?: htmlBootstrap.gatewayUrl
          initialAuthToken = htmlBootstrap.authToken
          initialNotaryToken = htmlBootstrap.notaryToken
          if (!htmlBootstrap.locale.isNullOrBlank()) {
            locale = htmlBootstrap.locale.replace("_", "-")
          }
        }
      }

      val resolvedVmId = vmId?.takeIf { it.isNotBlank() }
        ?: deriveVmIdFromGateway(gatewayUrl)
        ?: throw HatchBootstrapException(
          if (sessionUnavailableReason != null) {
            "Personal Muse VM is currently $sessionUnavailableReason. Tap Reconnect in a few seconds."
          } else {
            "Could not discover personal Muse VM ID from /api/session or muse.ai home. Verify active session or US/CA VPN."
          },
          isVmStarting = sessionUnavailableReason != null,
        )

      val resolvedGatewayUrl = gatewayUrl?.takeIf { it.isNotBlank() }
        ?: "wss://$resolvedVmId.metaaivm.com/"

      cachedVmMeta =
        CachedVmMeta(
          vmId = resolvedVmId,
          gatewayUrl = resolvedGatewayUrl,
          locale = locale,
          cachedAtMs = System.currentTimeMillis(),
        )

      val alreadyLive =
        sessionStatus.equals("live", ignoreCase = true) ||
          sessionStatus.equals("ready", ignoreCase = true) ||
          sessionStatus.equals("running", ignoreCase = true)
      if (wakeFirst && !alreadyLive) {
        wakeVm(resolvedVmId, accessToken, retryCount = 0, wakeTrigger = "mount")
      }

      // Refresh fresh Hatch admission token via POST /api/hatch/token
      val tokenPair = fetchHatchToken(resolvedGatewayUrl, resolvedVmId, accessToken)
      val finalAuthToken = tokenPair.first ?: initialAuthToken
        ?: throw HatchBootstrapException("Hatch admission token missing from /api/hatch/token response.")

      val finalNotary = tokenPair.second
        ?: initialNotaryToken
        ?: fetchNotaryToken(resolvedVmId, accessToken)

      HatchVmBootstrap(
        vmId = resolvedVmId,
        gatewayUrl = resolvedGatewayUrl,
        authToken = finalAuthToken,
        notaryToken = finalNotary,
        accessToken = accessToken,
        locale = locale,
      )
    }

  suspend fun wakeVm(
    vmId: String,
    accessToken: String? = null,
    retryCount: Int = 0,
    wakeTrigger: String = "mount",
  ): Boolean =
    withContext(Dispatchers.IO) {
      val bodyJson =
        if (wakeTrigger == "resume") {
          """{"vm_id":${quoteJson(vmId)},"retry_count":$retryCount,"connect_attempt_id":${quoteJson(UUID.randomUUID().toString())},"wake_trigger":"resume"}"""
        } else {
          """{"vm_id":${quoteJson(vmId)},"retry_count":$retryCount,"connect_attempt_id":${quoteJson(UUID.randomUUID().toString())},"wake_trigger":${quoteJson(wakeTrigger)},"open_id":${quoteJson(UUID.randomUUID().toString())},"away_ms":0}"""
        }
      val builder =
        Request.Builder()
          .url("$BASE_MUSE_URL/api/hatch/vm/wake")
          .post(bodyJson.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
      if (!accessToken.isNullOrBlank()) {
        builder.header("Authorization", "Bearer $accessToken")
      }
      runCatching {
        client.newCall(builder.build()).execute().use { resp ->
          resp.body?.string()
          resp.isSuccessful
        }
      }.getOrDefault(false)
    }

  suspend fun runInitialSetupProbeIfNeeded() = withContext(Dispatchers.IO) {
    if (hasSentSetupProbe) return@withContext
    hasSentSetupProbe = true
    coroutineScope {
      launch {
        runCatching {
          val req = Request.Builder().url("$BASE_MUSE_URL/api/hatch/stateful-sharing")
            .post("""{"enabled":false}""".toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()
          client.newCall(req).execute().close()
        }
      }
      launch {
        runCatching {
          val req = Request.Builder().url("$BASE_MUSE_URL/api/hatch/trpc/links.getLinkShimInfo").get().build()
          client.newCall(req).execute().close()
        }
      }
      launch {
        runCatching {
          val req = Request.Builder().url("$BASE_MUSE_URL/api/hatch/feature-invites/mine").get().build()
          client.newCall(req).execute().close()
        }
      }
      launch {
        runCatching {
          val req = Request.Builder().url("$BASE_MUSE_URL/api/client-ip").get().build()
          client.newCall(req).execute().close()
        }
      }
    }
  }

  private fun fetchAccessTokenOrThrowIfWaitlisted(runSaveAccount: Boolean = true): String? {
    if (runSaveAccount) {
      runCatching {
        val saveReq = Request.Builder()
          .url("$BASE_MUSE_URL/api/auth/save-account")
          .post(ByteArray(0).toRequestBody(null, 0, 0))
          .build()
        client.newCall(saveReq).execute().close()
      }
    }

    val req =
      Request.Builder()
        .url("$BASE_MUSE_URL/api/auth/check")
        .post(ByteArray(0).toRequestBody(null, 0, 0))
        .build()
    var admissionDenied = false
    val token =
      runCatching {
        client.newCall(req).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (resp.code == 403 && (raw.contains("hatchAdmissionInvalidated") || raw.contains("activation"))) {
            admissionDenied = true
            return@use null
          }
          if (!resp.isSuccessful) return@use null
          val obj = json.parseToJsonElement(raw).jsonObject
          authRepository.saveAuthCheckIdentity(
            viewerId = obj.str("viewer_id"),
            sessionBindingId = obj.str("session_binding_id"),
          )
          obj.str("access_token")
        }
      }.getOrNull()

    if (admissionDenied) {
      throw HatchBootstrapException(
        "Muse admission requires activation or US/CA region (HTTP 403). Redeem an invite code or check VPN.",
        isGeoGatedOrWaitlist = true,
      )
    }
    return token
  }

  private fun getSessionJson(): JsonObject? {
    val req =
      Request.Builder()
        .url("$BASE_MUSE_URL/api/session?vm_state=live")
        .get()
        .header("Accept", "application/json")
        .build()
    return runCatching {
      client.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful || raw.isBlank()) return@use null
        json.parseToJsonElement(raw).jsonObject
      }
    }.getOrNull()
  }

  private data class HtmlScrapeResult(
    val gatewayUrl: String?,
    val vmName: String?,
    val authToken: String?,
    val notaryToken: String?,
    val locale: String?,
    val isGeoGated: Boolean,
  )

  private fun scrapeHomeHtml(): HtmlScrapeResult? {
    val req =
      Request.Builder()
        .url("$BASE_MUSE_URL/")
        .get()
        .header(
          "Accept",
          "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        )
        .build()

    return try {
      client.newCall(req).execute().use { resp ->
        val html = resp.body?.string().orEmpty()
        val finalUrl = resp.request.url.toString()
        val normalized =
          html
            .replace("&quot;", "\"")
            .replace("\\\"", "\"")
            .replace("\\/", "/")
        val isGeoGated =
          finalUrl.contains("/access", ignoreCase = true) ||
            normalized.contains("\"isGeoGated\":true") ||
            normalized.contains("Join the waitlist for Muse", ignoreCase = true)

        HtmlScrapeResult(
          gatewayUrl = findJsonStringField(normalized, "gatewayUrl")
            ?: findJsonStringField(normalized, "activeGatewayUrl"),
          vmName = findJsonStringField(normalized, "vmName")
            ?: findJsonStringField(normalized, "vm_id"),
          authToken = findJsonStringField(normalized, "authToken"),
          notaryToken = findJsonStringField(normalized, "notaryToken"),
          locale = findJsonStringField(normalized, "viewerLocale"),
          isGeoGated = isGeoGated,
        )
      }
    } catch (_: IOException) {
      null
    }
  }

  private fun leaseStandardVm(accessToken: String?): JsonObject? {
    val builder =
      Request.Builder()
        .url("$BASE_MUSE_URL/api/hatch/lease-vm")
        .post("""{"vmType":"standard"}""".toRequestBody(jsonMediaType))
        .header("Content-Type", "application/json")
    if (!accessToken.isNullOrBlank()) {
      builder.header("Authorization", "Bearer $accessToken")
    }
    return runCatching {
      client.newCall(builder.build()).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful || raw.isBlank()) return@use null
        json.parseToJsonElement(raw).jsonObject
      }
    }.getOrNull()
  }

  private fun fetchHatchToken(
    gatewayUrl: String,
    vmId: String,
    accessToken: String?,
  ): Pair<String?, String?> {
    val payload =
      """{"vmAddress":${quoteJson(gatewayUrl)},"vmName":${quoteJson(vmId)}}"""
    val builder =
      Request.Builder()
        .url("$BASE_MUSE_URL/api/hatch/token")
        .post(payload.toRequestBody(jsonMediaType))
        .header("Content-Type", "application/json")
    if (!accessToken.isNullOrBlank()) {
      builder.header("Authorization", "Bearer $accessToken")
    }
    return client.newCall(builder.build()).execute().use { resp ->
      val raw = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        throw HatchBootstrapException(
          "POST /api/hatch/token failed (${resp.code}): ${raw.take(220)}"
        )
      }
      val obj = json.parseToJsonElement(raw).jsonObject
      val tok = obj.str("token")
      val notary = obj.str("notary_token") ?: obj.str("notaryToken")
      tok to notary
    }
  }

  private fun fetchNotaryToken(vmId: String, accessToken: String?): String? {
    val payload = """{"vmName":${quoteJson(vmId)}}"""
    val builder =
      Request.Builder()
        .url("$BASE_MUSE_URL/api/hatch/noise-notary-token")
        .post(payload.toRequestBody(jsonMediaType))
        .header("Content-Type", "application/json")
    if (!accessToken.isNullOrBlank()) {
      builder.header("Authorization", "Bearer $accessToken")
    }
    return runCatching {
      client.newCall(builder.build()).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful || raw.isBlank()) return@use null
        val obj = json.parseToJsonElement(raw).jsonObject
        obj.str("notaryToken") ?: obj.str("notary_token")
      }
    }.getOrNull()
  }

  private fun deriveVmIdFromGateway(gatewayUrl: String?): String? {
    if (gatewayUrl.isNullOrBlank()) return null
    val host =
      gatewayUrl
        .removePrefix("wss://")
        .removePrefix("https://")
        .substringBefore("/")
    return host.substringBefore(".").takeIf { it.isNotBlank() && it != "hatch" }
  }

  private fun findJsonStringField(text: String, field: String): String? {
    val regex = Regex(""""${Regex.escape(field)}"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""")
    val match = regex.find(text) ?: return null
    return match.groupValues.getOrNull(1)
  }

  private fun JsonObject.str(key: String): String? =
    this[key]?.let { el ->
      runCatching { el.jsonPrimitive.contentOrNull }.getOrNull()
    }?.takeIf { it.isNotBlank() }

  private fun quoteJson(value: String): String =
    buildString {
      append('"')
      for (c in value) {
        when (c) {
          '"' -> append("\\\"")
          '\\' -> append("\\\\")
          '\n' -> append("\\n")
          '\r' -> append("\\r")
          '\t' -> append("\\t")
          else -> append(c)
        }
      }
      append('"')
    }

  companion object {
    private const val BASE_MUSE_URL = "https://muse.ai"
  }
}
