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
  val isSessionExpired: Boolean = false,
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

  private fun failSessionExpired(message: String): Nothing {
    authRepository.invalidateMuseSessionCookies()
    clearCache()
    throw HatchBootstrapException(message, isSessionExpired = true)
  }

  suspend fun bootstrap(wakeFirst: Boolean = true, bypassCache: Boolean = false): HatchVmBootstrap =
    withContext(Dispatchers.IO) {
      if (!authRepository.hasActiveSessionCookie()) {
        failSessionExpired("Muse session expired or missing (hatch_sess). Please sign in again.")
      }

      val cached = cachedVmMeta?.takeIf { !bypassCache && System.currentTimeMillis() - it.cachedAtMs < 5 * 60_000L }
      if (cached != null) {
        val tokenResult =
          try {
            fetchHatchToken(cached.gatewayUrl, cached.vmId, null)
          } catch (e: HatchBootstrapException) {
            if (e.isSessionExpired) throw e
            null
          } catch (_: Throwable) {
            null
          }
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
      val (authCheck, sessionObj) =
        coroutineScope {
          val tokenDef = async { fetchAuthCheck(runSaveAccount = authRepository.getViewerId().isNullOrBlank()) }
          val sessDef = async { getSessionJson() }
          tokenDef.await() to sessDef.await()
        }
      val accessToken = authCheck.accessToken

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
        if ((vmId.isNullOrBlank() || sessionStatus == "none" || sessionStatus == "unavailable") && authCheck.admissionDeniedBody == null) {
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
      } else if (authCheck.admissionDeniedBody == null) {
        val leaseObj = leaseStandardVm(accessToken)
        if (leaseObj != null) {
          vmId = leaseObj.str("vmName") ?: leaseObj.str("vm_id")
          gatewayUrl = leaseObj.str("endpoint_url") ?: leaseObj.str("gatewayUrl") ?: leaseObj.str("gateway_url")
        }
      }

      // Only scrape heavy home HTML if /api/session and lease-vm did not provide VM identity
      if ((vmId.isNullOrBlank() || gatewayUrl.isNullOrBlank()) && authCheck.admissionDeniedBody == null) {
        val htmlBootstrap = scrapeHomeHtml()
        if (htmlBootstrap != null) {
          if (htmlBootstrap.isLoggedOut) {
            failSessionExpired("Muse session is logged out (/oidc/logged-out). Please sign in again.")
          }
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
        ?: if (authCheck.admissionDeniedBody != null) {
          throw buildAdmissionDeniedException(authCheck.admissionDeniedCode ?: 403, authCheck.admissionDeniedBody)
        } else {
          throw HatchBootstrapException(
            if (sessionUnavailableReason != null) {
              "Personal Muse VM is currently $sessionUnavailableReason. Tap Reconnect in a few seconds."
            } else {
              "Could not discover personal Muse VM ID from /api/session or muse.ai home. Verify active session or US/CA VPN."
            },
            isVmStarting = sessionUnavailableReason != null,
          )
        }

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
      val tokenPair =
        try {
          fetchHatchToken(resolvedGatewayUrl, resolvedVmId, accessToken)
        } catch (e: HatchBootstrapException) {
          if (!e.isSessionExpired && authCheck.admissionDeniedBody != null) {
            throw buildAdmissionDeniedException(authCheck.admissionDeniedCode ?: 403, authCheck.admissionDeniedBody)
          }
          throw e
        }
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

  private data class AuthCheckResult(
    val accessToken: String? = null,
    val admissionDeniedCode: Int? = null,
    val admissionDeniedBody: String? = null,
  )

  private fun buildAdmissionDeniedException(code: Int, rawBody: String): HatchBootstrapException {
    val parsed = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
    val reason = parsed?.str("reason") ?: ""
    val detail = parsed?.str("detail") ?: parsed?.str("message")
    val hint =
      when {
        reason.contains("geo", ignoreCase = true) || reason.contains("region", ignoreCase = true) || reason.contains("country", ignoreCase = true) ->
          "আপনার বর্তমান IP/VPN লোকেশন Muse সাপোর্ট করছে না (reason=$reason)। ভালো কোনো US বা Canada (CA) VPN সার্ভার কানেক্ট করে Reconnect VM চাপুন।"
        reason.contains("waitlist", ignoreCase = true) || reason.contains("activation", ignoreCase = true) || reason.contains("invite", ignoreCase = true) ->
          "এই অ্যাকাউন্টটি এখনো অ্যাক্টিভেট হয়নি (reason=$reason)। নিচে 'Redeem Invite Code' বাটনে ট্যাপ করে একটি ইনভাইট কোড রিডিম করুন।"
        else ->
          "Muse admission blocked (HTTP $code${if (reason.isNotBlank()) ", reason=$reason" else ""}). US/CA VPN পরিবর্তন করুন অথবা Invite Code রিডিম করুন।"
      }
    val summary =
      buildString {
        append(hint)
        if (!detail.isNullOrBlank()) {
          append("\nDetail: ").append(detail)
        }
        append("\nServer: ").append(rawBody.take(260))
      }
    return HatchBootstrapException(summary, isGeoGatedOrWaitlist = true)
  }

  private fun fetchAuthCheck(runSaveAccount: Boolean = true): AuthCheckResult {
    if (runSaveAccount) {
      try {
        val saveReq = Request.Builder()
          .url("$BASE_MUSE_URL/api/auth/save-account")
          .post(ByteArray(0).toRequestBody(null, 0, 0))
          .build()
        client.newCall(saveReq).execute().use { resp ->
          if (resp.code == 401) {
            failSessionExpired("Muse session expired on /api/auth/save-account (HTTP 401). Please sign in again.")
          }
        }
      } catch (e: HatchBootstrapException) {
        throw e
      } catch (_: Throwable) {
      }
    }

    val req =
      Request.Builder()
        .url("$BASE_MUSE_URL/api/auth/check")
        .post(ByteArray(0).toRequestBody(null, 0, 0))
        .build()
    var deniedCode: Int? = null
    var deniedBody: String? = null
    var sessionExpiredCode: Int? = null
    val token =
      runCatching {
        client.newCall(req).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          val isSessionReason =
            resp.code == 401 ||
              (raw.contains("hatchAdmissionInvalidated", ignoreCase = true) && raw.contains("\"reason\":\"session\"", ignoreCase = true)) ||
              raw.contains("Authentication required", ignoreCase = true)
          if (isSessionReason) {
            sessionExpiredCode = resp.code
            return@use null
          }
          if (resp.code == 403 && (raw.contains("hatchAdmissionInvalidated") || raw.contains("activation"))) {
            deniedCode = resp.code
            deniedBody = raw.ifBlank { """{"status":403}""" }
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

    if (sessionExpiredCode != null) {
      failSessionExpired("Muse session expired or invalidated (HTTP $sessionExpiredCode). Please sign in again.")
    }
    return AuthCheckResult(
      accessToken = token,
      admissionDeniedCode = deniedCode,
      admissionDeniedBody = deniedBody,
    )
  }

  private fun getSessionJson(): JsonObject? {
    val req =
      Request.Builder()
        .url("$BASE_MUSE_URL/api/session?vm_state=live")
        .get()
        .header("Accept", "application/json")
        .build()
    return try {
      client.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (resp.code == 401) {
          failSessionExpired("Muse session expired on /api/session (HTTP 401). Please sign in again.")
        }
        if (!resp.isSuccessful || raw.isBlank()) return@use null
        json.parseToJsonElement(raw).jsonObject
      }
    } catch (e: HatchBootstrapException) {
      throw e
    } catch (_: Throwable) {
      null
    }
  }

  private data class HtmlScrapeResult(
    val gatewayUrl: String?,
    val vmName: String?,
    val authToken: String?,
    val notaryToken: String?,
    val locale: String?,
    val isGeoGated: Boolean,
    val isLoggedOut: Boolean,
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
        val isLoggedOut =
          finalUrl.contains("/oidc/logged-out", ignoreCase = true) ||
            normalized.contains("\"hatch.login\"") ||
            !authRepository.hasActiveSessionCookie()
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
          isLoggedOut = isLoggedOut,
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
    return try {
      client.newCall(builder.build()).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (resp.code == 401) {
          failSessionExpired("Muse session expired on /api/hatch/lease-vm (HTTP 401). Please sign in again.")
        }
        if (!resp.isSuccessful || raw.isBlank()) return@use null
        json.parseToJsonElement(raw).jsonObject
      }
    } catch (e: HatchBootstrapException) {
      throw e
    } catch (_: Throwable) {
      null
    }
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
      if (resp.code == 401) {
        failSessionExpired("Muse session expired on /api/hatch/token (HTTP 401). Please sign in again.")
      }
      if (resp.code == 403) {
        throw buildAdmissionDeniedException(403, raw.ifBlank { """{"error":"Forbidden"}""" })
      }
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
