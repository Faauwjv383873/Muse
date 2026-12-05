package com.example.network.autorefer

import com.example.network.CaaEventItem
import com.example.network.CaaEventsBatchRequest
import com.example.network.ConfirmOtpRequest
import com.example.network.ConfirmOtpResponse
import com.example.network.HttpInspectorStore
import com.example.network.LiveApiInspectorInterceptor
import com.example.network.RegisterCompletionRequest
import com.example.network.SelectAccountRequest
import com.example.network.SendOtpRequest
import com.example.network.SendOtpResponse
import com.example.network.hatch.HatchBootstrap
import com.example.network.tempmail.TempMailAccount
import com.example.network.tempmail.TempMailCryptoAndOtp
import com.example.network.tempmail.TempMailMessage
import com.example.network.tempmail.TempMailProviderType
import com.example.network.tempmail.TempMailRepository
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

sealed class ReferralAttemptResult {
  data class Success(
    val email: String,
    val code: String,
    val redemptionStatus: String?,
    val message: String,
  ) : ReferralAttemptResult()

  data class Failure(
    val email: String,
    val code: String,
    val step: String,
    val errorMessage: String,
  ) : ReferralAttemptResult()
}

class AutoReferEngine(
  private val tempMailRepository: TempMailRepository,
  private val inspectorStore: HttpInspectorStore,
) {

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    isLenient = true
  }

  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

  private val sampleFirstNames = listOf(
    "Alex", "Jordan", "Taylor", "Morgan", "Sam", "Casey", "Riley", "Jamie", "Skyler", "Cameron",
  )
  private val sampleLastNames = listOf(
    "Miller", "Taylor", "Smith", "Johnson", "Williams", "Brown", "Jones", "Davis", "Wilson", "Anderson",
  )

  /**
   * Performs a single automated referral workflow matching the real native auth + OIDC pipeline:
   * 1. Generates disposable mailbox (with full-body hydration support)
   * 2. Initializes isolated Muse session (landing + restart + csrf + datr)
   * 3. Sends OTP to disposable mailbox
   * 4. Polls inbox + hydrates full message body until OTP is extracted
   * 5. Confirms OTP (and handles account_selection_required if present)
   * 6. Completes profile registration if completion_required (using server tos.content_version)
   * 7. Bootstraps Meta OIDC session (auth.meta.com -> hatch_sess cookie) + save-account + auth/check
   * 8. Redeems referral code with authenticated hatch_sess session
   */
  suspend fun executeSingleReferral(
    referralCode: String,
    iterationIndex: Int,
    mailMode: AutoReferMailMode = AutoReferMailMode.AUTO,
    onStepUpdate: (step: String, email: String?, otp: String?) -> Unit,
  ): ReferralAttemptResult = withContext(Dispatchers.IO) {
    val cleanCode = referralCode.trim().uppercase()
    var currentEmail: String? = null

    try {
      // 1. Create disposable email address
      onStepUpdate("Creating disposable email mailbox…", null, null)
      val mailboxAccount = createDisposableMailbox(mailMode, iterationIndex)
      val email = mailboxAccount.email
      currentEmail = email
      onStepUpdate("Mailbox ready: $email", email, null)

      // 2. Initialize isolated session
      onStepUpdate("Initializing fresh Muse session…", email, null)
      val isolatedSession = createIsolatedSession()
      val initResult = isolatedSession.initSession()
      val csrfToken = initResult.csrfToken
      if (csrfToken.isBlank()) {
        return@withContext ReferralAttemptResult.Failure(
          email = email,
          code = cleanCode,
          step = "Session Init",
          errorMessage = "Could not obtain CSRF token from Muse auth restart endpoint.",
        )
      }

      // 3. Send OTP
      onStepUpdate("Dispatching OTP to $email…", email, null)
      val sendOtpResult = isolatedSession.sendOtp(email)
      if (!sendOtpResult.isSuccess) {
        return@withContext ReferralAttemptResult.Failure(
          email = email,
          code = cleanCode,
          step = "Send OTP",
          errorMessage = sendOtpResult.errorMessage ?: "Failed to dispatch OTP to $email",
        )
      }

      // 4. Poll for OTP (including full-body fetch for mob2.temp-mail.org)
      onStepUpdate("Waiting for OTP email…", email, null)
      val otp = pollForOtpCode(mailboxAccount) { secRemaining ->
        onStepUpdate("Waiting for OTP email (${secRemaining}s)…", email, null)
      }
      if (otp.isNullOrBlank()) {
        return@withContext ReferralAttemptResult.Failure(
          email = email,
          code = cleanCode,
          step = "OTP Polling",
          errorMessage = "Timed out waiting for verification email on $email.",
        )
      }
      onStepUpdate("OTP received: $otp! Verifying…", email, otp)

      // 5. Confirm OTP
      val confirmResult =
        isolatedSession.confirmOtp(
          otp = otp,
          isRegisterFlow = sendOtpResult.isRegisterFlow,
        )
      if (!confirmResult.isSuccess) {
        return@withContext ReferralAttemptResult.Failure(
          email = email,
          code = cleanCode,
          step = "Confirm OTP",
          errorMessage = confirmResult.errorMessage ?: "OTP verification rejected.",
        )
      }

      var activeFrlToken = confirmResult.frlAccessToken

      // 5b. Handle rare account selection if returned
      if (confirmResult.needsAccountSelection && !confirmResult.selectedAccountId.isNullOrBlank()) {
        onStepUpdate("Selecting linked Meta account…", email, otp)
        val selResult = isolatedSession.selectAccount(confirmResult.selectedAccountId)
        if (!selResult.isSuccess) {
          return@withContext ReferralAttemptResult.Failure(
            email = email,
            code = cleanCode,
            step = "Select Account",
            errorMessage = selResult.errorMessage ?: "Account selection failed.",
          )
        }
        activeFrlToken = selResult.frlAccessToken ?: activeFrlToken
      }

      // 6. Complete registration if needed
      if (confirmResult.needsCompletion) {
        onStepUpdate("Completing profile registration…", email, otp)
        val firstName = sampleFirstNames.random()
        val lastName = sampleLastNames.random()
        val dobYear = (1995..2002).random()
        val dobMonth = (1..12).random().toString().padStart(2, '0')
        val dobDay = (1..28).random().toString().padStart(2, '0')
        val dob = "$dobYear-$dobMonth-$dobDay"
        val tosVersion =
          confirmResult.tosVersion
            ?: initResult.tosVersion
            ?: DEFAULT_TOS_VERSION
        val regResult = isolatedSession.completeRegistration(firstName, lastName, dob, tosVersion)
        if (!regResult.isSuccess) {
          return@withContext ReferralAttemptResult.Failure(
            email = email,
            code = cleanCode,
            step = "Register Profile",
            errorMessage = regResult.errorMessage ?: "Profile registration completion failed.",
          )
        }
        activeFrlToken = regResult.frlAccessToken ?: activeFrlToken
      }

      // 7. Bootstrap Meta OIDC session so hatch_sess cookie is issued for muse.ai
      if (!isolatedSession.hasMuseSessionCookie()) {
        val token = activeFrlToken
        if (token.isNullOrBlank()) {
          return@withContext ReferralAttemptResult.Failure(
            email = email,
            code = cleanCode,
            step = "OIDC Bootstrap",
            errorMessage = "Missing frl_access_token after verification; cannot establish muse.ai session.",
          )
        }
        onStepUpdate("Establishing Muse session (OIDC)…", email, otp)
        val oidcResult = isolatedSession.bootstrapMetaSession(token)
        if (!oidcResult.isSuccess) {
          return@withContext ReferralAttemptResult.Failure(
            email = email,
            code = cleanCode,
            step = "OIDC Bootstrap",
            errorMessage = oidcResult.errorMessage ?: "Meta OIDC session bootstrap failed.",
          )
        }
      }

      // 7b. Register user session on Muse (save-account + auth/check) before redeeming invite code
      onStepUpdate("Activating Muse account session…", email, otp)
      isolatedSession.postLoginWarmup()

      // 8. Redeem referral code
      onStepUpdate("Applying referral code: $cleanCode…", email, otp)
      val redeemResult = isolatedSession.redeemInviteCode(cleanCode)
      if (!redeemResult.isSuccess) {
        return@withContext ReferralAttemptResult.Failure(
          email = email,
          code = cleanCode,
          step = "Redeem Code",
          errorMessage = redeemResult.errorMessage ?: "Referral code redemption was rejected by server.",
        )
      }

      val successMessage = buildString {
        append("Referral #$iterationIndex successful!")
        if (!redeemResult.status.isNullOrBlank()) {
          append(" Status: ${redeemResult.status}")
        }
      }
      onStepUpdate(successMessage, email, otp)

      ReferralAttemptResult.Success(
        email = email,
        code = cleanCode,
        redemptionStatus = redeemResult.status ?: "REDEEMED",
        message = successMessage,
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      ReferralAttemptResult.Failure(
        email = currentEmail ?: "unknown@tempmail",
        code = cleanCode,
        step = "Execution",
        errorMessage = e.message ?: e.toString(),
      )
    }
  }

  private suspend fun createDisposableMailbox(
    mailMode: AutoReferMailMode,
    iterationIndex: Int,
  ): TempMailAccount {
    return when (mailMode) {
      AutoReferMailMode.RANDOM,
      AutoReferMailMode.AUTO -> {
        runCatching { tempMailRepository.createRandomMailbox() }
          .getOrElse { createDomainMailboxOrThrow() }
      }
      AutoReferMailMode.DOMAIN -> {
        runCatching { createDomainMailboxOrThrow() }
          .getOrElse { tempMailRepository.createRandomMailbox() }
      }
    }
  }

  private suspend fun createDomainMailboxOrThrow(): TempMailAccount {
    val domains = tempMailRepository.fetchAvailableDomains()
    val domain = domains.randomOrNull()?.name
      ?: throw IllegalStateException("No custom domains returned from temp-mail.io")
    val randomUser = "m${(1000..9999).random()}${(1000..9999).random()}"
    return tempMailRepository.createCustomDomainMailbox(randomUser, domain)
  }

  internal suspend fun pollForOtpCode(
    account: TempMailAccount,
    maxAttempts: Int = 45,
    delayMs: Long = 2000L,
    onCountdown: (Int) -> Unit,
  ): String? {
    var currentAccount = account
    val hydratedById = LinkedHashMap<String, TempMailMessage>()

    for (attempt in 1..maxAttempts) {
      val secRemaining = (((maxAttempts - attempt) * delayMs) / 1000L).toInt().coerceAtLeast(0)
      onCountdown(secRemaining)

      val outcome = runCatching { tempMailRepository.pollMessages(currentAccount) }.getOrNull()
      if (outcome != null) {
        val incoming =
          if (outcome.notModified) currentAccount.messages
          else outcome.messages + currentAccount.messages.filter { cur -> outcome.messages.none { it.id == cur.id } }

        val hydratedMessages =
          incoming.map { msg ->
            val cached = hydratedById[msg.id]
            when {
              cached != null && (cached.isFullBodyLoaded || !cached.extractedOtp.isNullOrBlank()) -> cached
              !msg.extractedOtp.isNullOrBlank() -> {
                hydratedById[msg.id] = msg
                msg
              }
              currentAccount.provider == TempMailProviderType.RANDOM && !msg.isFullBodyLoaded -> {
                // Critical: mob2.temp-mail.org /messages returns summaries without full HTML body;
                // fetch /messages/{id} before extracting OTP, matching TempMailViewModel.
                val full = runCatching {
                  tempMailRepository.fetchRandomFullMessage(currentAccount, msg.id)
                }.getOrNull()
                if (full != null) {
                  hydratedById[msg.id] = full
                  full
                } else {
                  msg
                }
              }
              else -> {
                hydratedById[msg.id] = msg
                msg
              }
            }
          }

        currentAccount =
          currentAccount.copy(
            messages = hydratedMessages,
            etag = outcome.newEtag ?: currentAccount.etag,
          )

        val otp =
          currentAccount.messages.firstNotNullOfOrNull { msg ->
            msg.extractedOtp?.takeIf { it.isNotBlank() }
              ?: TempMailCryptoAndOtp.extractOtpCode(
                subject = msg.subject,
                bodyPreview = msg.bodyPreview,
                bodyHtml = msg.bodyHtml,
                bodyText = msg.bodyText,
              )
          }
        if (!otp.isNullOrBlank()) {
          return otp
        }
      }

      if (attempt < maxAttempts) {
        delay(delayMs)
      }
    }
    return null
  }

  private fun createIsolatedSession(): IsolatedMuseClient {
    val inMemoryCookieJar = InMemoryCookieJar()
    val waterfallId = UUID.randomUUID().toString()
    val csrfHolder = arrayOfNulls<String>(1)

    val headerInterceptor = Interceptor { chain ->
      val original = chain.request()
      val builder =
        original
          .newBuilder()
          .header("User-Agent", BROWSER_USER_AGENT)
          .header("Accept-Language", "en-US,en;q=0.9")
          .header("sec-ch-ua", "\"Google Chrome\";v=\"131\", \"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\"")
          .header("sec-ch-ua-mobile", "?1")
          .header("sec-ch-ua-platform", "\"Android\"")

      val isMuseHost =
        original.url.host.equals("muse.ai", ignoreCase = true) ||
          original.url.host.endsWith(".muse.ai", ignoreCase = true)

      if (isMuseHost) {
        val path = original.url.encodedPath
        val isApiCall = path.startsWith("/api/")
        val isPost = original.method.equals("POST", ignoreCase = true)
        if (isApiCall || isPost) {
          builder.header("Origin", "https://muse.ai")
          if (original.header("Referer") == null) {
            builder.header("Referer", "https://muse.ai/")
          }
          builder.header("Sec-Fetch-Site", "same-origin")
          builder.header("Sec-Fetch-Mode", "cors")
          builder.header("Sec-Fetch-Dest", "empty")
          if (original.header("Accept") == null) {
            builder.header("Accept", "*/*")
          }
          if (path.startsWith("/api/auth/") && !path.endsWith("/caa-events")) {
            builder.header("x-hatch-waterfall-id", waterfallId)
            if (path.startsWith("/api/auth/native/")) {
              builder.header("x-hatch-caa-reg-entry-point", "login_home")
            }
            val csrf =
              csrfHolder[0]?.takeIf { it.isNotBlank() }
                ?: inMemoryCookieJar.getCookieValue("hatch_native_auth_csrf", "muse.ai")?.substringBefore(".")
            if (!csrf.isNullOrBlank() &&
              !path.endsWith("/restart") &&
              !path.endsWith("/save-account") &&
              !path.endsWith("/check") &&
              original.header("x-hatch-csrf-token") == null
            ) {
              builder.header("x-hatch-csrf-token", csrf)
            }
          }
        }
      }
      chain.proceed(builder.build())
    }

    val client =
      OkHttpClient.Builder()
        .cookieJar(inMemoryCookieJar)
        .addInterceptor(headerInterceptor)
        .addNetworkInterceptor(LiveApiInspectorInterceptor(inspectorStore))
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    return IsolatedMuseClient(
      client = client,
      cookieJar = inMemoryCookieJar,
      waterfallId = waterfallId,
      csrfHolder = csrfHolder,
      json = json,
      jsonMediaType = jsonMediaType,
    )
  }

  internal class InMemoryCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
      val now = System.currentTimeMillis()
      synchronized(this.cookies) {
        for (cookie in cookies) {
          this.cookies.removeAll { existing ->
            existing.name == cookie.name &&
              existing.domain.equals(cookie.domain, ignoreCase = true) &&
              existing.path == cookie.path
          }
          val isDeleted = cookie.expiresAt <= now || cookie.value.isBlank() || cookie.value == "deleted"
          if (!isDeleted) {
            this.cookies.add(cookie)
          }
        }
      }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
      val now = System.currentTimeMillis()
      synchronized(cookies) {
        cookies.removeAll { it.persistent && it.expiresAt <= now }
        return cookies.filter { it.matches(url) }
      }
    }

    fun getCookieValue(name: String, domainFilter: String? = null): String? {
      val now = System.currentTimeMillis()
      synchronized(cookies) {
        return cookies
          .lastOrNull { c ->
            c.name == name &&
              !(c.persistent && c.expiresAt <= now) &&
              c.value.isNotBlank() &&
              (domainFilter == null || c.domain.contains(domainFilter, ignoreCase = true))
          }
          ?.value
      }
    }
  }

  private class IsolatedMuseClient(
    private val client: OkHttpClient,
    private val cookieJar: InMemoryCookieJar,
    private val waterfallId: String,
    private val csrfHolder: Array<String?>,
    private val json: Json,
    private val jsonMediaType: okhttp3.MediaType,
  ) {
    @Volatile
    private var lastLandingReferer: String = "https://muse.ai/"

    @Volatile
    private var lastPostAuthReferer: String = "https://muse.ai/"

    data class SimpleOutcome(
      val isSuccess: Boolean,
      val errorMessage: String? = null,
      val isRegisterFlow: Boolean = true,
      val needsCompletion: Boolean = false,
      val needsAccountSelection: Boolean = false,
      val selectedAccountId: String? = null,
      val tosVersion: String? = null,
      val frlAccessToken: String? = null,
      val status: String? = null,
    )

    data class InitOutcome(
      val csrfToken: String,
      val tosVersion: String? = null,
    )

    fun hasMuseSessionCookie(): Boolean =
      !cookieJar.getCookieValue("hatch_sess", "muse.ai").isNullOrBlank()

    suspend fun initSession(): InitOutcome = withContext(Dispatchers.IO) {
      // 1. Visit landing page & track final referer
      val landingReq =
        Request.Builder()
          .url("https://muse.ai/")
          .get()
          .header(
            "Accept",
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
          )
          .build()
      runCatching {
        client.newCall(landingReq).execute().use { resp ->
          resp.body?.string()
          if (resp.isSuccessful) {
            lastLandingReferer = resp.request.url.toString()
          }
        }
      }

      // 2. Seed auth.meta.com datr cookie if missing
      if (cookieJar.getCookieValue("datr", "meta.com").isNullOrBlank()) {
        runCatching {
          val metaSeed =
            Request.Builder()
              .url("https://auth.meta.com/")
              .get()
              .header(
                "Accept",
                "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
              )
              .build()
          client.newCall(metaSeed).execute().close()
        }
      }

      // 3. Call restart endpoint
      val restartReq =
        Request.Builder()
          .url("https://muse.ai/api/auth/native/restart")
          .post("{}".toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .header("Referer", lastLandingReferer)
          .build()

      var csrf = ""
      var tosVersion: String? = null
      runCatching {
        client.newCall(restartReq).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          val parsed = runCatching {
            json.decodeFromString<com.example.network.RestartAuthResponse>(body)
          }.getOrNull()
          csrf = parsed?.csrfToken.orEmpty()
          tosVersion = parsed?.tos?.contentVersion
        }
      }

      if (csrf.isBlank()) {
        val cookieVal = cookieJar.getCookieValue("hatch_native_auth_csrf", "muse.ai")
        csrf = cookieVal?.substringBefore(".") ?: ""
      }
      if (csrf.isNotBlank()) {
        csrfHolder[0] = csrf
        runCatching {
          client.newCall(
            Request.Builder().url("https://muse.ai/api/consent/status").get().header("Referer", lastLandingReferer).build()
          ).execute().close()
        }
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

      InitOutcome(csrfToken = csrf, tosVersion = tosVersion)
    }

    suspend fun sendOtp(email: String): SimpleOutcome = withContext(Dispatchers.IO) {
      val payload = json.encodeToString(SendOtpRequest(contactPoint = email.trim(), region = "US"))
      val req =
        Request.Builder()
          .url("https://muse.ai/api/auth/native/send-otp")
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .build()

      try {
        client.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            val errObj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            val errMsg = errObj?.get("detail")?.jsonPrimitive?.content
              ?: errObj?.get("message")?.jsonPrimitive?.content
              ?: errObj?.get("error")?.jsonPrimitive?.content
            return@use SimpleOutcome(isSuccess = false, errorMessage = errMsg ?: "HTTP ${resp.code}: $body")
          }
          val parsed = runCatching { json.decodeFromString<SendOtpResponse>(body) }.getOrElse { SendOtpResponse() }
          val isRegister = parsed.flow != "login"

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
          if (isRegister) {
            postCaaEvents(
              listOf(
                CaaEventItem(
                  table = "caa_acquisition_client_events_rl",
                  eventName = "registration_flow_state",
                  state = "registration_start",
                  eventCategory = "registration_funnel",
                  eventStep = "contactpoint",
                  eventFlow = "ntm",
                  entryPoint = "login_home",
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
                  entryPoint = "login_home",
                  waterfallId = waterfallId,
                ),
              )
            )
          }
          SimpleOutcome(isSuccess = true, isRegisterFlow = isRegister)
        }
      } catch (e: Throwable) {
        SimpleOutcome(isSuccess = false, errorMessage = e.message ?: e.toString())
      }
    }

    suspend fun confirmOtp(otp: String, isRegisterFlow: Boolean): SimpleOutcome = withContext(Dispatchers.IO) {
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
              entryPoint = "login_home",
              waterfallId = waterfallId,
            )
          )
        )
      }

      val payload =
        json.encodeToString(
          ConfirmOtpRequest(
            otpCode = otp.trim(),
            rememberDevice = true,
            supportsMuseLinkTransparency = true,
            securityKeyRelatedOrigins = true,
          )
        )
      val req =
        Request.Builder()
          .url("https://muse.ai/api/auth/native/confirm-otp")
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .build()

      try {
        client.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            val errObj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            val errMsg = errObj?.get("detail")?.jsonPrimitive?.content
              ?: errObj?.get("message")?.jsonPrimitive?.content
            return@use SimpleOutcome(isSuccess = false, errorMessage = errMsg ?: "HTTP ${resp.code}: $body")
          }
          val parsed = runCatching { json.decodeFromString<ConfirmOtpResponse>(body) }.getOrElse { ConfirmOtpResponse() }
          val needsComp = parsed.registrationState == "completion_required"
          val needsAccSel = parsed.registrationState == "account_selection_required" && parsed.accounts.isNotEmpty()
          val tos = parsed.tos?.contentVersion
          val frlToken = parsed.authMetaSession?.frlAccessToken

          if (needsComp) {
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
                  entryPoint = "login_home",
                  waterfallId = waterfallId,
                ),
                CaaEventItem(
                  table = "caa_acquisition_client_events_rl",
                  eventName = "registration_flow_state",
                  state = "birthday_start",
                  eventCategory = "registration_funnel",
                  eventStep = "birthday",
                  eventFlow = "ntm",
                  entryPoint = "login_home",
                  waterfallId = waterfallId,
                ),
              )
            )
          }

          SimpleOutcome(
            isSuccess = true,
            needsCompletion = needsComp,
            needsAccountSelection = needsAccSel,
            selectedAccountId = parsed.accounts.firstOrNull()?.accountId,
            tosVersion = tos,
            frlAccessToken = frlToken,
          )
        }
      } catch (e: Throwable) {
        SimpleOutcome(isSuccess = false, errorMessage = e.message ?: e.toString())
      }
    }

    suspend fun selectAccount(accountId: String): SimpleOutcome = withContext(Dispatchers.IO) {
      val payload = json.encodeToString(SelectAccountRequest(accountId = accountId, rememberDevice = true))
      val req =
        Request.Builder()
          .url("https://muse.ai/api/auth/native/select-account")
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .build()

      try {
        client.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            return@use SimpleOutcome(isSuccess = false, errorMessage = "Select account HTTP ${resp.code}: $body")
          }
          val parsed = runCatching { json.decodeFromString<ConfirmOtpResponse>(body) }.getOrElse { ConfirmOtpResponse() }
          SimpleOutcome(
            isSuccess = true,
            needsCompletion = parsed.registrationState == "completion_required",
            tosVersion = parsed.tos?.contentVersion,
            frlAccessToken = parsed.authMetaSession?.frlAccessToken,
          )
        }
      } catch (e: Throwable) {
        SimpleOutcome(isSuccess = false, errorMessage = e.message ?: e.toString())
      }
    }

    suspend fun completeRegistration(
      firstName: String,
      lastName: String,
      dateOfBirth: String,
      tosVersion: String,
    ): SimpleOutcome = withContext(Dispatchers.IO) {
      postCaaEvents(
        listOf(
          CaaEventItem(
            table = "caa_acquisition_client_events_rl",
            eventName = "registration_flow_state",
            state = "birthday_next",
            eventCategory = "registration_funnel",
            eventStep = "birthday",
            eventFlow = "ntm",
            entryPoint = "login_home",
            waterfallId = waterfallId,
          ),
          CaaEventItem(
            table = "caa_acquisition_client_events_rl",
            eventName = "registration_flow_state",
            state = "create_attempt",
            eventCategory = "registration_funnel",
            eventStep = "account_creation",
            eventFlow = "ntm",
            entryPoint = "login_home",
            contactPointType = "EMAIL_ADDRESS",
            waterfallId = waterfallId,
          ),
        )
      )

      val payload =
        json.encodeToString(
          RegisterCompletionRequest(
            dateOfBirth = dateOfBirth,
            firstName = firstName,
            lastName = lastName,
            tosContentVersion = tosVersion,
            rememberDevice = true,
          )
        )
      val req =
        Request.Builder()
          .url("https://muse.ai/api/auth/native/register-completion")
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .build()

      try {
        client.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            if (body.contains("registrationBlocked", ignoreCase = true)) {
              return@use SimpleOutcome(
                isSuccess = false,
                errorMessage = "Meta WAF blocked registration (HTTP ${resp.code} registrationBlocked). Switch VPN server or disable datacenter IP and retry.",
              )
            }
            val errObj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            val errMsg = errObj?.get("detail")?.jsonPrimitive?.content
              ?: errObj?.get("message")?.jsonPrimitive?.content
            return@use SimpleOutcome(isSuccess = false, errorMessage = errMsg ?: "HTTP ${resp.code}: $body")
          }
          val parsed = runCatching { json.decodeFromString<ConfirmOtpResponse>(body) }.getOrElse { ConfirmOtpResponse() }
          SimpleOutcome(
            isSuccess = true,
            frlAccessToken = parsed.authMetaSession?.frlAccessToken,
          )
        }
      } catch (e: Throwable) {
        SimpleOutcome(isSuccess = false, errorMessage = e.message ?: e.toString())
      }
    }

    suspend fun bootstrapMetaSession(frlAccessToken: String): SimpleOutcome = withContext(Dispatchers.IO) {
      if (cookieJar.getCookieValue("datr", "meta.com").isNullOrBlank()) {
        runCatching {
          val seedReq =
            Request.Builder()
              .url("https://auth.meta.com/")
              .get()
              .header(
                "Accept",
                "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
              )
              .build()
          client.newCall(seedReq).execute().close()
        }
      }

      val formBody = FormBody.Builder().add("frl_access_token", frlAccessToken).build()
      val request =
        Request.Builder()
          .url("https://auth.meta.com/hatch/session/bootstrap/")
          .post(formBody)
          .header("Content-Type", "application/x-www-form-urlencoded")
          .header(
            "Accept",
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
          )
          .header("Origin", "https://muse.ai")
          .header("Referer", "https://muse.ai/")
          .header("Sec-Fetch-Site", "cross-site")
          .header("Sec-Fetch-Mode", "navigate")
          .header("Sec-Fetch-Dest", "document")
          .header("Upgrade-Insecure-Requests", "1")
          .build()

      try {
        client.newCall(request).execute().use { resp ->
          resp.body?.string()
          val finalUrl = resp.request.url.toString()
          if (resp.isSuccessful && hasMuseSessionCookie() && !finalUrl.contains("/oidc/logged-out", ignoreCase = true)) {
            lastPostAuthReferer = finalUrl
            SimpleOutcome(isSuccess = true)
          } else {
            SimpleOutcome(
              isSuccess = false,
              errorMessage = "OIDC bootstrap did not produce an active hatch_sess cookie (HTTP ${resp.code}, final=$finalUrl)",
            )
          }
        }
      } catch (e: Throwable) {
        SimpleOutcome(isSuccess = false, errorMessage = e.message ?: e.toString())
      }
    }

    suspend fun postLoginWarmup() = withContext(Dispatchers.IO) {
      runCatching {
        val consentReq = Request.Builder().url("https://muse.ai/api/consent/status").get().header("Referer", lastPostAuthReferer).build()
        client.newCall(consentReq).execute().close()
      }
      runCatching {
        val saveReq =
          Request.Builder()
            .url("https://muse.ai/api/auth/save-account")
            .post(ByteArray(0).toRequestBody(null, 0, 0))
            .header("Referer", lastPostAuthReferer)
            .build()
        client.newCall(saveReq).execute().close()
      }
      runCatching {
        val checkReq =
          Request.Builder()
            .url("https://muse.ai/api/auth/check")
            .post(ByteArray(0).toRequestBody(null, 0, 0))
            .header("Referer", lastPostAuthReferer)
            .build()
        client.newCall(checkReq).execute().close()
      }
    }

    suspend fun redeemInviteCode(code: String): SimpleOutcome = withContext(Dispatchers.IO) {
      val payload = """{"code":${quoteJson(code.trim().uppercase())},"supportsRedemptionStatus":true}"""
      val req =
        Request.Builder()
          .url("https://muse.ai/api/hatch/invite-code/redeem")
          .post(payload.toRequestBody(jsonMediaType))
          .header("Referer", "https://muse.ai/settings")
          .header("Content-Type", "application/json")
          .build()

      try {
        client.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
          val success = resp.isSuccessful && (obj?.get("success")?.jsonPrimitive?.content != "false")
          val redStatus = obj?.get("redemptionStatus")?.jsonPrimitive?.content
            ?: obj?.get("status")?.jsonPrimitive?.content
          val errMsg = if (!success) {
            val rawErr = obj?.get("error")?.jsonPrimitive?.content
              ?: obj?.get("message")?.jsonPrimitive?.content
              ?: "HTTP ${resp.code}: $body"
            if (resp.code == 403) {
              val vercelId = resp.header("x-vercel-id")
              val ipInfo = HatchBootstrap.probeClientIpSummary(client, json)
              HatchBootstrap.formatRedeem403Message(
                code = resp.code,
                rawError = rawErr,
                vercelIdHeader = vercelId,
                clientIpInfo = ipInfo,
              )
            } else {
              rawErr
            }
          } else null

          SimpleOutcome(isSuccess = success, errorMessage = errMsg, status = redStatus)
        }
      } catch (e: Throwable) {
        SimpleOutcome(isSuccess = false, errorMessage = e.message ?: e.toString())
      }
    }

    private fun postCaaEvents(events: List<CaaEventItem>) {
      val payload = json.encodeToString(CaaEventsBatchRequest(events = events))
      val request =
        Request.Builder()
          .url("https://muse.ai/api/auth/caa-events")
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .build()
      runCatching { client.newCall(request).execute().close() }
    }

    companion object {
      private fun quoteJson(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""
    }
  }

  companion object {
    private const val DEFAULT_TOS_VERSION = "ntm_create_account:default_v1_meta_account_v3+docs_v2"
    private const val BROWSER_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
  }
}
