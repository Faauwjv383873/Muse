package com.example.network

import android.content.Context
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

@Serializable
data class PersistedVmMeta(
  val vmId: String,
  val gatewayUrl: String,
  val locale: String,
  val cachedAtMs: Long,
)

class MuseAuthRepository(context: Context) {

  private val appContext = context.applicationContext
  private val prefs = appContext.getSharedPreferences(PREFS_SESSION, Context.MODE_PRIVATE)

  val cookieJar = PersistentCookieJar(appContext)
  val inspectorStore = HttpInspectorStore()

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    isLenient = true
  }

  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

  @Volatile
  private var waterfallId: String = loadOrCreateWaterfallId()

  @Volatile
  private var nativeCsrfToken: String? = prefs.getString(KEY_NATIVE_CSRF, null)

  @Volatile
  private var lastLandingReferer: String = "$BASE_MUSE_URL/"

  @Volatile
  private var lastPostAuthReferer: String = "$BASE_MUSE_URL/"

  data class CachedAuthCheckSnapshot(
    val result: PostLoginCallResult,
    val vercelIdHeader: String?,
    val recordedAtMs: Long,
  )

  data class CachedSessionSnapshot(
    val statusCode: Int?,
    val rawBody: String,
    val recordedAtMs: Long,
  )

  private val saveAccountMutex = Mutex()
  private val authCheckMutex = Mutex()
  private val liveSessionMutex = Mutex()
  private val statefulSharingMutex = Mutex()

  @Volatile private var cachedSaveAccountResult: Pair<PostLoginCallResult, Long>? = null
  @Volatile private var cachedAuthCheckSnapshot: CachedAuthCheckSnapshot? = null
  @Volatile private var cachedLiveSessionSnapshot: CachedSessionSnapshot? = null
  @Volatile private var lastStatefulSharingCompletedAtMs: Long = 0L
  @Volatile private var lastVmWokenPair: Pair<String, Long>? = null

  private val headerInterceptor = Interceptor { chain ->
    val original = chain.request()
    val builder =
      original
        .newBuilder()
        .header("User-Agent", ANDROID_CHROME_USER_AGENT)
        .header("Accept-Language", "en-US,en;q=0.9")
        .header("sec-ch-ua", "\"Google Chrome\";v=\"131\", \"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\"")
        .header("sec-ch-ua-mobile", "?1")
        .header("sec-ch-ua-platform", "\"Android\"")

    if (isMuseHost(original.url)) {
      val path = original.url.encodedPath
      val isApiCall = path.startsWith("/api/")
      val hasNextAction = original.header("next-action") != null
      val hasRsc = original.header("rsc") != null
      val isPost = original.method.equals("POST", ignoreCase = true)

      if (isApiCall || hasNextAction || hasRsc || isPost) {
        if (isApiCall || hasNextAction || isPost) {
          builder.header("Origin", BASE_MUSE_URL)
        }
        if (original.header("Referer") == null) {
          builder.header("Referer", "$BASE_MUSE_URL/")
        }
        builder.header("Sec-Fetch-Site", "same-origin")
        builder.header("Sec-Fetch-Mode", "cors")
        builder.header("Sec-Fetch-Dest", "empty")

        val isAuthApi = path.startsWith("/api/auth/")
        if (isAuthApi && !path.endsWith("/caa-events")) {
          builder.header("x-hatch-waterfall-id", waterfallId)
          if (path.startsWith("/api/auth/native/")) {
            builder.header("x-hatch-caa-reg-entry-point", ENTRY_POINT)
          }
          val csrf = resolveActiveCsrfToken()
          if (!csrf.isNullOrBlank() && !path.endsWith("/restart") && !path.endsWith("/save-account") && !path.endsWith("/check")) {
            builder.header("x-hatch-csrf-token", csrf)
          }
        }

        if (original.header("Accept") == null) {
          builder.header("Accept", if (hasNextAction) "text/x-component" else "*/*")
        }
      }
    }

    chain.proceed(builder.build())
  }

  private val client: OkHttpClient =
    OkHttpClient.Builder()
      .cookieJar(cookieJar)
      .addInterceptor(headerInterceptor)
      .addNetworkInterceptor(LiveApiInspectorInterceptor(inspectorStore))
      .followRedirects(true)
      .followSslRedirects(true)
      .pingInterval(20, TimeUnit.SECONDS)
      .connectTimeout(25, TimeUnit.SECONDS)
      .readTimeout(25, TimeUnit.SECONDS)
      .writeTimeout(25, TimeUnit.SECONDS)
      .build()

  val cookiesFlow: StateFlow<List<StoredCookie>> = cookieJar.cookies
  val inspectorEntriesFlow: StateFlow<List<HttpInspectorEntry>> = inspectorStore.entries

  val httpClient: OkHttpClient
    get() = client

  val jsonCodec: Json
    get() = json

  fun getOrCreateNodeId(): String {
    val existing = prefs.getString(KEY_NODE_ID, null)
    if (!existing.isNullOrBlank()) return existing
    val created = UUID.randomUUID().toString()
    prefs.edit().putString(KEY_NODE_ID, created).apply()
    return created
  }

  fun getWaterfallId(): String = waterfallId

  /**
   * x-hatch-csrf-token header uses the unsigned csrf_token returned by
   * POST /api/auth/native/restart (which matches the prefix before '.' in hatch_native_auth_csrf).
   */
  fun resolveActiveCsrfToken(): String? {
    val cookieVal = cookieJar.getCookieValue("hatch_native_auth_csrf", "muse.ai")
    if (cookieVal.isNullOrBlank()) {
      nativeCsrfToken = null
      return null
    }
    val cookiePrefix = cookieVal.substringBefore(".").takeIf { it.isNotBlank() }
    val stored = nativeCsrfToken?.takeIf { it.isNotBlank() }
    if (stored != null && (cookiePrefix == null || cookieVal.startsWith(stored))) {
      return stored
    }
    return cookiePrefix
  }

  fun getSavedFrlAccountId(): String? = prefs.getString(KEY_FRL_ACCOUNT_ID, null)

  fun getSavedEmail(): String = prefs.getString(KEY_SAVED_EMAIL, "") ?: ""

  fun getViewerId(): String? = prefs.getString(KEY_VIEWER_ID, null)

  fun getSessionBindingId(): String? = prefs.getString(KEY_SESSION_BINDING_ID, null)

  fun saveAuthCheckIdentity(viewerId: String?, sessionBindingId: String?) {
    val editor = prefs.edit()
    if (!viewerId.isNullOrBlank()) editor.putString(KEY_VIEWER_ID, viewerId)
    if (!sessionBindingId.isNullOrBlank()) editor.putString(KEY_SESSION_BINDING_ID, sessionBindingId)
    editor.apply()
  }

  fun hasActiveSessionCookie(): Boolean =
    !cookieJar.getCookieValue("hatch_sess", "muse.ai").isNullOrBlank()

  fun invalidateMuseSessionCookies() {
    cookieJar.removeCookiesByName("hatch_sess", "muse.ai")
    lastPostAuthReferer = "$BASE_MUSE_URL/"
    clearBootstrapCoalesceCache()
    prefs.edit()
      .remove(KEY_FRL_ACCOUNT_ID)
      .remove(KEY_VIEWER_ID)
      .remove(KEY_SESSION_BINDING_ID)
      .remove(KEY_VM_META)
      .remove(KEY_WORKSPACE_SNAPSHOT)
      .apply()
  }

  fun clearSession() {
    cookieJar.clearAll()
    nativeCsrfToken = null
    lastLandingReferer = "$BASE_MUSE_URL/"
    lastPostAuthReferer = "$BASE_MUSE_URL/"
    clearBootstrapCoalesceCache()
    waterfallId = UUID.randomUUID().toString()
    prefs.edit().clear().putString(KEY_WATERFALL_ID, waterfallId).apply()
  }

  fun getPersistedVmMeta(maxAgeMs: Long = 12 * 60 * 60_000L): PersistedVmMeta? {
    val raw = prefs.getString(KEY_VM_META, null) ?: return null
    val parsed = runCatching { json.decodeFromString<PersistedVmMeta>(raw) }.getOrNull() ?: return null
    if (parsed.vmId.isBlank() || parsed.gatewayUrl.isBlank()) return null
    if (System.currentTimeMillis() - parsed.cachedAtMs > maxAgeMs) return null
    return parsed
  }

  fun savePersistedVmMeta(vmId: String, gatewayUrl: String, locale: String) {
    if (vmId.isBlank() || gatewayUrl.isBlank()) return
    val encoded =
      runCatching {
        json.encodeToString(
          PersistedVmMeta(
            vmId = vmId,
            gatewayUrl = gatewayUrl,
            locale = locale,
            cachedAtMs = System.currentTimeMillis(),
          )
        )
      }.getOrNull() ?: return
    prefs.edit().putString(KEY_VM_META, encoded).apply()
  }

  fun clearPersistedVmMeta() {
    prefs.edit().remove(KEY_VM_META).apply()
  }

  fun getPersistedWorkspaceSnapshot(
    maxAgeMs: Long = 7 * 24 * 60 * 60_000L,
  ): com.example.network.workspace.MuseWorkspaceSnapshot? {
    val raw = prefs.getString(KEY_WORKSPACE_SNAPSHOT, null) ?: return null
    val parsed =
      runCatching {
        json.decodeFromString<com.example.network.workspace.MuseWorkspaceSnapshot>(raw)
      }.getOrNull() ?: return null
    if (System.currentTimeMillis() - parsed.savedAtMs > maxAgeMs) return null
    return parsed
  }

  fun savePersistedWorkspaceSnapshot(snapshot: com.example.network.workspace.MuseWorkspaceSnapshot) {
    val encoded = runCatching { json.encodeToString(snapshot) }.getOrNull() ?: return
    prefs.edit().putString(KEY_WORKSPACE_SNAPSHOT, encoded).apply()
  }

  fun clearPersistedWorkspaceSnapshot() {
    prefs.edit().remove(KEY_WORKSPACE_SNAPSHOT).apply()
  }

  fun getAppearanceMode(): Int = prefs.getInt(KEY_APPEARANCE_MODE, 2).coerceIn(0, 2)

  fun saveAppearanceMode(mode: Int) {
    prefs.edit().putInt(KEY_APPEARANCE_MODE, mode.coerceIn(0, 2)).apply()
  }

  fun clearBootstrapCoalesceCache() {
    cachedSaveAccountResult = null
    cachedAuthCheckSnapshot = null
    cachedLiveSessionSnapshot = null
    lastStatefulSharingCompletedAtMs = 0L
    lastVmWokenPair = null
  }

  fun wasStatefulSharingCompletedRecently(ttlMs: Long = 60_000L): Boolean =
    System.currentTimeMillis() - lastStatefulSharingCompletedAtMs < ttlMs

  fun wasVmWokenRecently(vmId: String, ttlMs: Long = 12_000L): Boolean {
    val pair = lastVmWokenPair ?: return false
    return pair.first == vmId && (System.currentTimeMillis() - pair.second < ttlMs)
  }

  fun markVmWoken(vmId: String) {
    if (vmId.isNotBlank()) {
      lastVmWokenPair = vmId to System.currentTimeMillis()
    }
  }

  fun clearInspectorLogs() {
    inspectorStore.clear()
  }

  /**
   * Step 0:
   * 1) GET https://muse.ai/ (follows aymh redirect chain to https://muse.ai/?aymh_complete=1)
   * 2) POST https://muse.ai/api/auth/native/restart with {} to obtain csrf_token and set
   *    hatch_native_auth_csrf, hatch_native_auth_temp, hatch_native_auth_device, hatch_native_auth_state.
   * 3) Emit contactpoint_page_shown telemetry to /api/auth/caa-events.
   */
  suspend fun initializeSession(): ApiCallOutcome<RestartAuthResponse> =
    withContext(Dispatchers.IO) {
      val landingOutcome = fetchLandingPage("$BASE_MUSE_URL/")
      if (landingOutcome is ApiCallOutcome.Failure) {
        return@withContext landingOutcome
      }

      if (cookieJar.getCookieValue("datr", "meta.com").isNullOrBlank()) {
        runCatching {
          val metaSeed =
            Request.Builder()
              .url("$META_AUTH_URL/")
              .get()
              .header(
                "Accept",
                "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
              )
              .build()
          client.newCall(metaSeed).execute().close()
        }
      }

      val restartOutcome = callNativeRestart()
      if (restartOutcome is ApiCallOutcome.Success) {
        fetchConsentStatus()
        postCaaEvents(
          listOf(
            CaaEventItem(
              table = "caa_login_client_events_rl",
              eventName = "contactpoint_page_shown",
              eventCategory = "contactpoint_page_interaction",
              eventFlow = "login_manual",
              eventStep = "contactpoint",
              waterfallId = waterfallId,
            )
          )
        )
      }
      restartOutcome
    }

  private fun fetchLandingPage(url: String): ApiCallOutcome<String> {
    val request =
      Request.Builder()
        .url(url)
        .get()
        .header(
          "Accept",
          "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        )
        .build()

    val outcome =
      try {
        client.newCall(request).execute().use { response ->
          val bodyText = response.body?.string().orEmpty()
          val finalUrl = response.request.url.toString()
          if (response.isSuccessful) {
            lastLandingReferer = finalUrl
            ApiCallOutcome.Success(finalUrl, response.code, bodyText)
          } else {
            ApiCallOutcome.Failure(
              MuseApiErrorDetail(
                endpoint = url,
                statusCode = response.code,
                statusMessage = response.message.ifBlank { "HTTP ${response.code}" },
                rawBody = bodyText.ifBlank { "(empty response body)" },
              )
            )
          }
        }
      } catch (e: IOException) {
        ApiCallOutcome.Failure(
          MuseApiErrorDetail(
            endpoint = url,
            statusCode = null,
            statusMessage = e.javaClass.simpleName,
            rawBody = e.message ?: e.toString(),
          )
        )
      }

    if (outcome is ApiCallOutcome.Failure && outcome.error.statusCode == 103) {
      val redirectUrl =
        Regex("""href=["']([^"']+)["']""")
          .find(outcome.error.rawBody)
          ?.groupValues
          ?.getOrNull(1)
      if (!redirectUrl.isNullOrBlank()) {
        return fetchLandingPage(redirectUrl)
      }
    }
    return outcome
  }

  private fun callNativeRestart(): ApiCallOutcome<RestartAuthResponse> {
    val url = "$BASE_MUSE_URL/api/auth/native/restart"
    val request =
      Request.Builder()
        .url(url)
        .post("{}".toRequestBody(jsonMediaType))
        .header("Content-Type", "application/json")
        .header("Referer", lastLandingReferer)
        .build()

    return executeRawCall(url, request) { code, bodyText ->
      val parsed =
        runCatching { json.decodeFromString<RestartAuthResponse>(bodyText) }
          .getOrElse { RestartAuthResponse() }
      val token =
        parsed.csrfToken?.takeIf { it.isNotBlank() }
          ?: cookieJar.getCookieValue("hatch_native_auth_csrf", "muse.ai")?.substringBefore(".")
      if (!token.isNullOrBlank()) {
        nativeCsrfToken = token
        prefs.edit().putString(KEY_NATIVE_CSRF, token).apply()
      }
      ApiCallOutcome.Success(parsed, code, bodyText)
    }
  }

  /**
   * Step 1: POST https://muse.ai/api/auth/native/send-otp + real CAA telemetry events.
   */
  suspend fun sendOtp(email: String, region: String): ApiCallOutcome<SendOtpResponse> =
    withContext(Dispatchers.IO) {
      val trimmedEmail = email.trim()
      prefs.edit().putString(KEY_SAVED_EMAIL, trimmedEmail).apply()

      if (resolveActiveCsrfToken().isNullOrBlank()) {
        val initOutcome = initializeSession()
        if (initOutcome is ApiCallOutcome.Failure) {
          return@withContext initOutcome
        }
      }

      val payload = json.encodeToString(SendOtpRequest(contactPoint = trimmedEmail, region = region))
      val url = "$BASE_MUSE_URL/api/auth/native/send-otp"
      val request =
        Request.Builder()
          .url(url)
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .build()

      val outcome =
        executeRawCall(url, request) { code, bodyText ->
          val parsed =
            runCatching { json.decodeFromString<SendOtpResponse>(bodyText) }
              .getOrElse { SendOtpResponse() }
          ApiCallOutcome.Success(parsed, code, bodyText)
        }

      postCaaEvents(
        listOf(
          CaaEventItem(
            table = "caa_login_client_events_rl",
            eventName = "contactpoint_continue_clicked",
            eventCategory = "contactpoint_page_interaction",
            eventFlow = "login_manual",
            eventStep = "contactpoint",
            contactPointType = "EMAIL_ADDRESS",
            waterfallId = waterfallId,
          )
        )
      )

      if (outcome is ApiCallOutcome.Success) {
        val isRegister = outcome.data.flow == "register"
        val events =
          if (isRegister) {
            listOf(
              CaaEventItem(
                table = "caa_login_client_events_rl",
                eventName = "password_saving_start",
                eventCategory = "impression",
                eventFlow = "ntm",
                eventStep = "otp",
                extraClientData = mapOf("is_native" to "1", "is_checked" to "1"),
                waterfallId = waterfallId,
              ),
              CaaEventItem(
                table = "caa_acquisition_client_events_rl",
                eventName = "registration_flow_state",
                state = "registration_start",
                eventCategory = "registration_funnel",
                eventStep = "contactpoint",
                eventFlow = "ntm",
                entryPoint = ENTRY_POINT,
                contactPointType = "EMAIL_ADDRESS",
                extraClientData = mapOf("is_native" to "1", "flow_source" to "server"),
                waterfallId = waterfallId,
              ),
              CaaEventItem(
                table = "caa_acquisition_client_events_rl",
                eventName = "confirmation_flow_state",
                state = "confirmation_start",
                eventCategory = "confirmation_funnel",
                eventStep = "confirmation",
                contactPointType = "EMAIL_ADDRESS",
                extraClientData = mapOf("is_native" to "1", "flow_source" to "server"),
                eventFlow = "ntm",
                entryPoint = ENTRY_POINT,
                waterfallId = waterfallId,
              ),
            )
          } else {
            listOf(
              CaaEventItem(
                table = "caa_login_client_events_rl",
                eventName = "otp_page_shown",
                eventCategory = "otp_page_interaction",
                eventFlow = "login_manual",
                eventStep = "otp",
                contactPointType = "EMAIL_ADDRESS",
                waterfallId = waterfallId,
              )
            )
          }
        postCaaEvents(events)
      }
      outcome
    }

  /**
   * Step 2: POST https://muse.ai/api/auth/native/confirm-otp
   * Existing accounts return auth_meta_session immediately.
   * New accounts return registration_state="completion_required" + tos.content_version.
   */
  suspend fun confirmOtp(
    otpCode: String,
    rememberDevice: Boolean,
    isRegisterFlow: Boolean,
  ): ApiCallOutcome<ConfirmOtpResponse> =
    withContext(Dispatchers.IO) {
      if (isRegisterFlow) {
        postCaaEvents(
          listOf(
            CaaEventItem(
              table = "caa_acquisition_client_events_rl",
              eventName = "confirmation_flow_state",
              state = "confirmation_next",
              eventCategory = "confirmation_funnel",
              eventStep = "confirmation",
              contactPointType = "EMAIL_ADDRESS",
              extraClientData = mapOf("is_native" to "1", "flow_source" to "server"),
              eventFlow = "ntm",
              entryPoint = ENTRY_POINT,
              waterfallId = waterfallId,
            )
          )
        )
      } else {
        postCaaEvents(
          listOf(
            CaaEventItem(
              table = "caa_login_client_events_rl",
              eventName = "login_button_clicked",
              eventCategory = "login_interaction",
              eventFlow = "login_manual",
              eventStep = "otp",
              waterfallId = waterfallId,
            ),
            CaaEventItem(
              table = "caa_login_client_events_rl",
              eventName = "login_attempt",
              eventCategory = "login_attempt",
              eventFlow = "login_manual",
              eventStep = "otp",
              waterfallId = waterfallId,
            ),
          )
        )
      }

      val payload =
        json.encodeToString(
          ConfirmOtpRequest(
            otpCode = otpCode.trim(),
            rememberDevice = rememberDevice,
            supportsMuseLinkTransparency = true,
            securityKeyRelatedOrigins = true,
          )
        )
      val url = "$BASE_MUSE_URL/api/auth/native/confirm-otp"
      val request =
        Request.Builder()
          .url(url)
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .build()

      val outcome =
        executeRawCall(url, request) { code, bodyText ->
          val parsed =
            runCatching { json.decodeFromString<ConfirmOtpResponse>(bodyText) }
              .getOrElse { ConfirmOtpResponse() }
          val accountId = parsed.authMetaSession?.frlAccountId
          if (!accountId.isNullOrBlank()) {
            prefs.edit().putString(KEY_FRL_ACCOUNT_ID, accountId).apply()
          }
          ApiCallOutcome.Success(parsed, code, bodyText)
        }

      if (outcome is ApiCallOutcome.Success) {
        val data = outcome.data
        if (data.registrationState == "completion_required") {
          postCaaEvents(
            listOf(
              CaaEventItem(
                table = "caa_acquisition_client_events_rl",
                eventName = "confirmation_flow_state",
                state = "confirmation_success",
                eventCategory = "confirmation_funnel",
                eventStep = "confirmation",
                contactPointType = "EMAIL_ADDRESS",
                extraClientData = mapOf("is_native" to "1", "flow_source" to "server"),
                eventFlow = "ntm",
                entryPoint = ENTRY_POINT,
                waterfallId = waterfallId,
              )
            )
          )
          postCaaEvents(
            listOf(
              CaaEventItem(
                table = "caa_acquisition_client_events_rl",
                eventName = "registration_flow_state",
                state = "birthday_start",
                eventCategory = "registration_funnel",
                eventStep = "birthday",
                eventFlow = "ntm",
                entryPoint = ENTRY_POINT,
                waterfallId = waterfallId,
              )
            )
          )
        } else if (data.registrationState == "account_selection_required") {
          postCaaEvents(
            listOf(
              CaaEventItem(
                table = "caa_login_client_events_rl",
                eventName = "account_selection_shown",
                eventCategory = "login_interaction",
                eventFlow = "login_manual",
                eventStep = "account_selector",
                waterfallId = waterfallId,
              )
            )
          )
        } else if (data.authMetaSession != null) {
          postCaaEvents(
            listOf(
              CaaEventItem(
                table = "caa_login_client_events_rl",
                eventName = "login_success",
                eventCategory = "login_success",
                eventFlow = "login_manual",
                eventStep = "otp",
                loggedInIdentifier = data.authMetaSession.frlAccountId,
                waterfallId = waterfallId,
              )
            )
          )
        }
      }
      outcome
    }

  /**
   * Step 2A (Multi/linked Meta account selector):
   * POST https://muse.ai/api/auth/native/select-account
   * Submits selected account_id + remember_device when confirm-otp returns registration_state="account_selection_required".
   */
  suspend fun selectAccount(
    accountId: String,
    rememberDevice: Boolean,
  ): ApiCallOutcome<ConfirmOtpResponse> =
    withContext(Dispatchers.IO) {
      val payload =
        json.encodeToString(
          SelectAccountRequest(
            accountId = accountId,
            rememberDevice = rememberDevice,
          )
        )
      val url = "$BASE_MUSE_URL/api/auth/native/select-account"
      val request =
        Request.Builder()
          .url(url)
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .build()

      val outcome =
        executeRawCall(url, request) { code, bodyText ->
          val parsed =
            runCatching { json.decodeFromString<ConfirmOtpResponse>(bodyText) }
              .getOrElse { ConfirmOtpResponse() }
          val resolvedAccountId = parsed.authMetaSession?.frlAccountId
          if (!resolvedAccountId.isNullOrBlank()) {
            prefs.edit().putString(KEY_FRL_ACCOUNT_ID, resolvedAccountId).apply()
          }
          ApiCallOutcome.Success(parsed, code, bodyText)
        }

      if (outcome is ApiCallOutcome.Success) {
        val loggedId = outcome.data.authMetaSession?.frlAccountId
        postCaaEvents(
          listOf(
            CaaEventItem(
              table = "caa_login_client_events_rl",
              eventName = "login_success",
              eventCategory = "login_success",
              eventFlow = "login_manual",
              eventStep = "account_selector",
              loggedInIdentifier = loggedId,
              extraClientData = mapOf("is_native" to "1", "is_2fa" to "false"),
              waterfallId = waterfallId,
            )
          )
        )
      }
      outcome
    }

  /**
   * Step 2B (Sign-up flow for new emails):
   * POST https://muse.ai/api/auth/native/register-completion
   */
  suspend fun completeRegistration(
    firstName: String,
    lastName: String,
    dateOfBirth: String,
    tosContentVersion: String,
    rememberDevice: Boolean,
  ): ApiCallOutcome<ConfirmOtpResponse> =
    withContext(Dispatchers.IO) {
      val cleanFirst = firstName.trim().ifBlank { "Alex" }
      val cleanLast = lastName.trim().ifBlank { "User" }
      val cleanDob = dateOfBirth.trim()

      postCaaEvents(
        listOf(
          CaaEventItem(
            table = "caa_acquisition_client_events_rl",
            eventName = "registration_flow_state",
            state = "birthday_next",
            eventCategory = "registration_funnel",
            eventStep = "birthday",
            eventFlow = "ntm",
            entryPoint = ENTRY_POINT,
            waterfallId = waterfallId,
          ),
          CaaEventItem(
            table = "caa_acquisition_client_events_rl",
            eventName = "registration_flow_state",
            state = "create_attempt",
            eventCategory = "registration_funnel",
            eventStep = "account_creation",
            eventFlow = "ntm",
            entryPoint = ENTRY_POINT,
            contactPointType = "EMAIL_ADDRESS",
            waterfallId = waterfallId,
          ),
        )
      )

      val payload =
        json.encodeToString(
          RegisterCompletionRequest(
            dateOfBirth = cleanDob,
            firstName = cleanFirst,
            lastName = cleanLast,
            tosContentVersion = tosContentVersion,
            rememberDevice = rememberDevice,
          )
        )
      val url = "$BASE_MUSE_URL/api/auth/native/register-completion"
      val request =
        Request.Builder()
          .url(url)
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .build()

      val outcome =
        executeRawCall(url, request) { code, bodyText ->
          val parsed =
            runCatching { json.decodeFromString<ConfirmOtpResponse>(bodyText) }
              .getOrElse { ConfirmOtpResponse() }
          val accountId = parsed.authMetaSession?.frlAccountId
          if (!accountId.isNullOrBlank()) {
            prefs.edit().putString(KEY_FRL_ACCOUNT_ID, accountId).apply()
          }
          ApiCallOutcome.Success(parsed, code, bodyText)
        }

      if (outcome is ApiCallOutcome.Success) {
        val createdId = outcome.data.authMetaSession?.frlAccountId
        postCaaEvents(
          listOf(
            CaaEventItem(
              table = "caa_acquisition_client_events_rl",
              eventName = "registration_flow_state",
              state = "create_success",
              eventCategory = "registration_funnel",
              eventStep = "account_creation",
              eventFlow = "ntm",
              entryPoint = ENTRY_POINT,
              contactPointType = "EMAIL_ADDRESS",
              createdUserId = createdId,
              waterfallId = waterfallId,
            ),
            CaaEventItem(
              table = "caa_login_client_events_rl",
              eventName = "login_success",
              eventCategory = "login_success",
              eventFlow = "ntm",
              eventStep = "tos",
              extraClientData =
                mapOf(
                  "is_native" to "1",
                  "login_source" to "Registration",
                  "login_credential_type" to "new_account",
                  "is_2fa" to "false",
                ),
              loggedInIdentifier = createdId,
              waterfallId = waterfallId,
            ),
          )
        )
      }
      outcome
    }

  data class MetaBootstrapResult(
    val statusCode: Int,
    val finalUrl: String,
    val isAccessWaitlist: Boolean,
  )

  /**
   * Step 3: POST https://auth.meta.com/hatch/session/bootstrap/ with frl_access_token
   * following 302 redirect to https://auth.meta.com/oidc/callback/?code=...&state=... and back to muse.ai.
   */
  suspend fun bootstrapMetaSession(frlAccessToken: String): ApiCallOutcome<MetaBootstrapResult> =
    withContext(Dispatchers.IO) {
      if (cookieJar.getCookieValue("datr", "meta.com").isNullOrBlank()) {
        runCatching {
          val seedReq =
            Request.Builder()
              .url("$META_AUTH_URL/")
              .get()
              .header(
                "Accept",
                "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
              )
              .build()
          client.newCall(seedReq).execute().close()
        }
      }

      val url = "$META_AUTH_URL/hatch/session/bootstrap/"
      val formBody = FormBody.Builder().add("frl_access_token", frlAccessToken).build()

      val request =
        Request.Builder()
          .url(url)
          .post(formBody)
          .header("Content-Type", "application/x-www-form-urlencoded")
          .header(
            "Accept",
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
          )
          .header("Origin", BASE_MUSE_URL)
          .header("Referer", "$BASE_MUSE_URL/")
          .header("Sec-Fetch-Site", "cross-site")
          .header("Sec-Fetch-Mode", "navigate")
          .header("Sec-Fetch-Dest", "document")
          .header("Upgrade-Insecure-Requests", "1")
          .build()

      try {
        client.newCall(request).execute().use { response ->
          val bodyText = response.body?.string().orEmpty()
          val finalUrl = response.request.url.toString()
          if (response.isSuccessful) {
            lastPostAuthReferer = finalUrl
            val isWaitlist =
              finalUrl.contains("/access", ignoreCase = true) ||
                bodyText.contains(""""isGeoGated":true""") ||
                bodyText.contains("Join the waitlist for Muse", ignoreCase = true)
            ApiCallOutcome.Success(
              MetaBootstrapResult(
                statusCode = response.code,
                finalUrl = finalUrl,
                isAccessWaitlist = isWaitlist,
              ),
              response.code,
              bodyText,
            )
          } else {
            ApiCallOutcome.Failure(
              MuseApiErrorDetail(
                endpoint = url,
                statusCode = response.code,
                statusMessage = response.message.ifBlank { "HTTP ${response.code}" },
                rawBody = bodyText.ifBlank { "(empty response body)" },
              )
            )
          }
        }
      } catch (e: IOException) {
        ApiCallOutcome.Failure(
          MuseApiErrorDetail(
            endpoint = url,
            statusCode = null,
            statusMessage = e.javaClass.simpleName,
            rawBody = e.message ?: e.toString(),
          )
        )
      }
    }

  /**
   * Step 4: Post-login API calls executed sequentially against production endpoints.
   */
  suspend fun fetchConsentStatus(): PostLoginCallResult =
    executePostLoginEndpoint(
      label = "Consent Status",
      method = "GET",
      url = "$BASE_MUSE_URL/api/consent/status",
      jsonBody = null,
    )

  suspend fun saveAccount(forceRefresh: Boolean = false): PostLoginCallResult =
    saveAccountMutex.withLock {
      val cached = cachedSaveAccountResult
      if (!forceRefresh && cached != null && cached.first.isSuccess &&
        System.currentTimeMillis() - cached.second < 30_000L
      ) {
        return@withLock cached.first
      }
      val res =
        executePostLoginEndpoint(
          label = "Save Account",
          method = "POST",
          url = "$BASE_MUSE_URL/api/auth/save-account",
          jsonBody = null,
        )
      if (res.isSuccess) {
        cachedSaveAccountResult = res to System.currentTimeMillis()
      }
      res
    }

  suspend fun checkAuthAdmission(forceRefresh: Boolean = false): PostLoginCallResult =
    ensureAuthCheckSnapshot(forceRefresh = forceRefresh).result

  suspend fun ensureAuthCheckSnapshot(forceRefresh: Boolean = false): CachedAuthCheckSnapshot =
    authCheckMutex.withLock {
      val cached = cachedAuthCheckSnapshot
      if (!forceRefresh && cached != null &&
        System.currentTimeMillis() - cached.recordedAtMs < 12_000L
      ) {
        return@withLock cached
      }
      val (result, vercelId) =
        executePostLoginEndpointWithHeaders(
          label = "Auth Check",
          method = "POST",
          url = "$BASE_MUSE_URL/api/auth/check",
          jsonBody = null,
        )
      val raw = result.rawBody
      if (result.isSuccess && !raw.isNullOrBlank()) {
        runCatching {
          val obj = json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
          val vId = (obj?.get("viewer_id") as? kotlinx.serialization.json.JsonPrimitive)?.content
          val sbId = (obj?.get("session_binding_id") as? kotlinx.serialization.json.JsonPrimitive)?.content
          saveAuthCheckIdentity(vId, sbId)
        }
      }
      val snapshot =
        CachedAuthCheckSnapshot(
          result = result,
          vercelIdHeader = vercelId,
          recordedAtMs = System.currentTimeMillis(),
        )
      cachedAuthCheckSnapshot = snapshot
      snapshot
    }

  suspend fun statefulSharing(forceRefresh: Boolean = false): PostLoginCallResult =
    statefulSharingMutex.withLock {
      if (!forceRefresh && wasStatefulSharingCompletedRecently(60_000L)) {
        return@withLock PostLoginCallResult(
          label = "Stateful Sharing",
          method = "POST",
          endpoint = "$BASE_MUSE_URL/api/hatch/stateful-sharing",
          statusCode = 200,
          rawBody = """{"ok":true,"cached":true}""",
          errorMessage = null,
          isLoading = false,
        )
      }
      val res =
        executePostLoginEndpoint(
          label = "Stateful Sharing",
          method = "POST",
          url = "$BASE_MUSE_URL/api/hatch/stateful-sharing",
          jsonBody = """{"enabled":false}""",
        )
      if (res.isSuccess) {
        lastStatefulSharingCompletedAtMs = System.currentTimeMillis()
      }
      res
    }

  suspend fun ensureLiveSessionSnapshot(forceRefresh: Boolean = false): CachedSessionSnapshot =
    liveSessionMutex.withLock {
      val cached = cachedLiveSessionSnapshot
      if (!forceRefresh && cached != null &&
        System.currentTimeMillis() - cached.recordedAtMs < 8_000L
      ) {
        return@withLock cached
      }
      withContext(Dispatchers.IO) {
        var sessionCode: Int? = null
        var sessionRaw = ""
        runCatching {
          val sessReq =
            Request.Builder()
              .url("$BASE_MUSE_URL/api/session?vm_state=live")
              .get()
              .header("Accept", "application/json")
              .header("Referer", lastPostAuthReferer)
              .build()
          client.newCall(sessReq).execute().use { resp ->
            sessionCode = resp.code
            sessionRaw = resp.body?.string().orEmpty()
          }
        }
        val snap =
          CachedSessionSnapshot(
            statusCode = sessionCode,
            rawBody = sessionRaw,
            recordedAtMs = System.currentTimeMillis(),
          )
        if (sessionCode in 200..299 && sessionRaw.isNotBlank()) {
          cachedLiveSessionSnapshot = snap
        }
        snap
      }
    }

  suspend fun wakeVm(): PostLoginCallResult =
    withContext(Dispatchers.IO) {
      val sessSnap = ensureLiveSessionSnapshot(forceRefresh = false)
      val sessionCode = sessSnap.statusCode
      val sessionRaw = sessSnap.rawBody
      var realVmId: String? = null
      var vmStatus: String? = null

      if (sessionCode in 200..299 && sessionRaw.isNotBlank()) {
        runCatching {
          val obj = json.parseToJsonElement(sessionRaw) as? kotlinx.serialization.json.JsonObject
          realVmId =
            (obj?.get("vm_id") as? kotlinx.serialization.json.JsonPrimitive)?.content
              ?: (obj?.get("vmName") as? kotlinx.serialization.json.JsonPrimitive)?.content
          vmStatus = (obj?.get("status") as? kotlinx.serialization.json.JsonPrimitive)?.content
        }
      }

      val resolvedVmId = realVmId
      if (resolvedVmId.isNullOrBlank()) {
        return@withContext PostLoginCallResult(
          label = "VM Wake",
          method = "GET",
          endpoint = "$BASE_MUSE_URL/api/session?vm_state=live",
          statusCode = sessionCode,
          rawBody = sessionRaw.ifBlank { "(no vm_id assigned yet)" },
          errorMessage = null,
          isLoading = false,
        )
      }

      if (vmStatus.equals("live", ignoreCase = true) || vmStatus.equals("ready", ignoreCase = true) || vmStatus.equals("running", ignoreCase = true)) {
        return@withContext PostLoginCallResult(
          label = "VM Wake",
          method = "GET",
          endpoint = "$BASE_MUSE_URL/api/session?vm_state=live",
          statusCode = sessionCode ?: 200,
          rawBody = sessionRaw,
          errorMessage = null,
          isLoading = false,
        )
      }

      val wakePayload =
        json.encodeToString(
          VmWakeRequest(
            vmId = resolvedVmId,
            retryCount = 0,
            connectAttemptId = UUID.randomUUID().toString(),
            wakeTrigger = "mount",
            openId = UUID.randomUUID().toString(),
            awayMs = 0L,
          )
        )
      val wakeResult =
        executePostLoginEndpoint(
          label = "VM Wake",
          method = "POST",
          url = "$BASE_MUSE_URL/api/hatch/vm/wake",
          jsonBody = wakePayload,
        )
      if (wakeResult.isSuccess) {
        markVmWoken(resolvedVmId)
      }
      wakeResult
    }

  private fun postCaaEvents(events: List<CaaEventItem>) {
    val url = "$BASE_MUSE_URL/api/auth/caa-events"
    val payload = json.encodeToString(CaaEventsBatchRequest(events = events))
    val request =
      Request.Builder()
        .url(url)
        .post(payload.toRequestBody(jsonMediaType))
        .header("Content-Type", "application/json")
        .build()

    runCatching {
      client.newCall(request).execute().use { response ->
        response.body?.string()
      }
    }
  }

  suspend fun postFalcoEvent(eventName: String, payloadJson: String = "{}") =
    withContext(Dispatchers.IO) {
      val url = "$BASE_MUSE_URL/api/falco"
      val tsMs = System.currentTimeMillis()
      val sid = UUID.randomUUID().toString()
      val body =
        """{"app_id":"hatch-web","sessionId":"$sid","events":[{"name":"$eventName","time":$tsMs,"data":$payloadJson}]}"""
      val request =
        Request.Builder()
          .url(url)
          .post(body.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .header("Referer", lastPostAuthReferer)
          .build()
      runCatching {
        client.newCall(request).execute().use { response ->
          response.body?.string()
        }
      }
    }

  private suspend fun executePostLoginEndpoint(
    label: String,
    method: String,
    url: String,
    jsonBody: String?,
  ): PostLoginCallResult =
    executePostLoginEndpointWithHeaders(label, method, url, jsonBody).first

  private suspend fun executePostLoginEndpointWithHeaders(
    label: String,
    method: String,
    url: String,
    jsonBody: String?,
  ): Pair<PostLoginCallResult, String?> =
    withContext(Dispatchers.IO) {
      val builder = Request.Builder().url(url).header("Referer", lastPostAuthReferer)
      if (method == "POST") {
        if (jsonBody != null) {
          builder.post(jsonBody.toRequestBody(jsonMediaType))
          builder.header("Content-Type", "application/json")
        } else {
          builder.post(ByteArray(0).toRequestBody(null, 0, 0))
        }
      } else {
        builder.get()
      }

      try {
        client.newCall(builder.build()).execute().use { response ->
          val rawBody = response.body?.string().orEmpty()
          val vercelId = response.header("x-vercel-id")
          PostLoginCallResult(
            label = label,
            method = method,
            endpoint = url,
            statusCode = response.code,
            rawBody = rawBody.ifBlank { "(empty)" },
            errorMessage =
              if (response.isSuccessful) null else "HTTP ${response.code} ${response.message}".trim(),
            isLoading = false,
          ) to vercelId
        }
      } catch (e: IOException) {
        PostLoginCallResult(
          label = label,
          method = method,
          endpoint = url,
          statusCode = null,
          rawBody = null,
          errorMessage = "${e.javaClass.simpleName}: ${e.message}",
          isLoading = false,
        ) to null
      }
    }

  private inline fun <T> executeRawCall(
    endpoint: String,
    request: Request,
    onSuccess: (statusCode: Int, bodyText: String) -> ApiCallOutcome<T>,
  ): ApiCallOutcome<T> {
    return try {
      client.newCall(request).execute().use { response: Response ->
        val bodyText = response.body?.string().orEmpty()
        if (response.isSuccessful) {
          onSuccess(response.code, bodyText)
        } else {
          ApiCallOutcome.Failure(
            MuseApiErrorDetail(
              endpoint = endpoint,
              statusCode = response.code,
              statusMessage = response.message.ifBlank { "HTTP ${response.code}" },
              rawBody = bodyText.ifBlank { "(empty response body)" },
            )
          )
        }
      }
    } catch (e: IOException) {
      ApiCallOutcome.Failure(
        MuseApiErrorDetail(
          endpoint = endpoint,
          statusCode = null,
          statusMessage = e.javaClass.simpleName,
          rawBody = e.message ?: e.toString(),
        )
      )
    }
  }

  private fun isMuseHost(url: HttpUrl): Boolean =
    url.host.equals("muse.ai", ignoreCase = true) ||
      url.host.endsWith(".muse.ai", ignoreCase = true)

  private fun loadOrCreateWaterfallId(): String {
    val existing = prefs.getString(KEY_WATERFALL_ID, null)
    if (!existing.isNullOrBlank()) return existing
    val created = UUID.randomUUID().toString()
    prefs.edit().putString(KEY_WATERFALL_ID, created).apply()
    return created
  }

  companion object {
    private const val BASE_MUSE_URL = "https://muse.ai"
    private const val META_AUTH_URL = "https://auth.meta.com"
    private const val ENTRY_POINT = "login_home"
    private const val ANDROID_CHROME_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private const val PREFS_SESSION = "muse_auth_session_meta"
    private const val KEY_WATERFALL_ID = "waterfall_id"
    private const val KEY_NATIVE_CSRF = "native_csrf"
    private const val KEY_FRL_ACCOUNT_ID = "frl_account_id"
    private const val KEY_SAVED_EMAIL = "saved_email"
    private const val KEY_NODE_ID = "hatch_node_id"
    private const val KEY_VIEWER_ID = "viewer_id"
    private const val KEY_SESSION_BINDING_ID = "session_binding_id"
    private const val KEY_VM_META = "persisted_vm_meta"
    private const val KEY_WORKSPACE_SNAPSHOT = "persisted_workspace_snapshot"
    private const val KEY_APPEARANCE_MODE = "appearance_mode"
  }
}
