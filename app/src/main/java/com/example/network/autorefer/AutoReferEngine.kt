package com.example.network.autorefer

import com.example.network.CaaEventItem
import com.example.network.CaaEventsBatchRequest
import com.example.network.HttpInspectorStore
import com.example.network.LiveApiInspectorInterceptor
import com.example.network.tempmail.TempMailAccount
import com.example.network.tempmail.TempMailRepository
import java.io.IOException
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

  private val sampleFirstNames = listOf("Alex", "Jordan", "Taylor", "Morgan", "Sam", "Casey", "Riley", "Jamie", "Skyler", "Cameron")
  private val sampleLastNames = listOf("Miller", "Taylor", "Smith", "Johnson", "Williams", "Brown", "Jones", "Davis", "Wilson", "Anderson")

  /**
   * Performs a single automated referral workflow:
   * 1. Generates disposable mailbox
   * 2. Initializes isolated Muse session (restart + csrf)
   * 3. Sends OTP to disposable mailbox
   * 4. Polls inbox until OTP is extracted
   * 5. Confirms OTP
   * 6. Completes registration if required
   * 7. Redeems referral code
   */
  suspend fun executeSingleReferral(
    referralCode: String,
    iterationIndex: Int,
    onStepUpdate: (step: String, email: String?) -> Unit,
  ): ReferralAttemptResult = withContext(Dispatchers.IO) {
    val cleanCode = referralCode.trim().uppercase()
    var currentEmail: String? = null

    try {
      // 1. Create disposable email address
      onStepUpdate("Creating disposable email mailbox…", null)
      val mailboxAccount = createDisposableMailbox()
      val email = mailboxAccount.email
      currentEmail = email
      onStepUpdate("Mailbox created: $email", email)

      // 2. Initialize isolated session
      onStepUpdate("Initializing fresh Muse session…", email)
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
      onStepUpdate("Dispatching OTP to $email…", email)
      val sendOtpSuccess = isolatedSession.sendOtp(email, csrfToken)
      if (!sendOtpSuccess.isSuccess) {
        return@withContext ReferralAttemptResult.Failure(
          email = email,
          code = cleanCode,
          step = "Send OTP",
          errorMessage = sendOtpSuccess.errorMessage ?: "Failed to dispatch OTP to $email",
        )
      }

      // 4. Poll for OTP
      onStepUpdate("Waiting for OTP verification email…", email)
      val otp = pollForOtpCode(mailboxAccount) { secRemaining ->
        onStepUpdate("Waiting for OTP email ($secRemaining s)…", email)
      }
      if (otp.isNullOrBlank()) {
        return@withContext ReferralAttemptResult.Failure(
          email = email,
          code = cleanCode,
          step = "OTP Polling",
          errorMessage = "Timed out waiting for verification email on $email.",
        )
      }
      onStepUpdate("OTP received: $otp! Verifying…", email)

      // 5. Confirm OTP
      val confirmResult = isolatedSession.confirmOtp(otp, csrfToken)
      if (!confirmResult.isSuccess) {
        return@withContext ReferralAttemptResult.Failure(
          email = email,
          code = cleanCode,
          step = "Confirm OTP",
          errorMessage = confirmResult.errorMessage ?: "OTP verification rejected.",
        )
      }

      // 6. Complete registration if needed
      if (confirmResult.needsCompletion) {
        onStepUpdate("Completing profile registration…", email)
        val firstName = sampleFirstNames.random()
        val lastName = sampleLastNames.random()
        val tosVersion = confirmResult.tosVersion ?: "1"
        val regResult = isolatedSession.completeRegistration(firstName, lastName, tosVersion, csrfToken)
        if (!regResult.isSuccess) {
          return@withContext ReferralAttemptResult.Failure(
            email = email,
            code = cleanCode,
            step = "Register Profile",
            errorMessage = regResult.errorMessage ?: "Profile registration completion failed.",
          )
        }
      }

      // 7. Redeem referral code
      onStepUpdate("Applying referral code: $cleanCode…", email)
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
      onStepUpdate(successMessage, email)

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

  private suspend fun createDisposableMailbox(): TempMailAccount {
    return try {
      tempMailRepository.createRandomMailbox()
    } catch (e: Exception) {
      // Fallback: Use custom domain mailbox if random generator is busy
      val domains = runCatching { tempMailRepository.fetchAvailableDomains() }.getOrNull().orEmpty()
      val domain = domains.firstOrNull()?.name ?: "tempmail.io"
      val randomUser = "usr${(100000..999999).random()}"
      tempMailRepository.createCustomDomainMailbox(randomUser, domain)
    }
  }

  private suspend fun pollForOtpCode(
    account: TempMailAccount,
    onCountdown: (Int) -> Unit,
  ): String? {
    var currentAccount = account
    val maxAttempts = 20
    val delayMs = 3000L

    for (attempt in 1..maxAttempts) {
      val secRemaining = (maxAttempts - attempt) * 3
      onCountdown(secRemaining)

      val outcome = runCatching { tempMailRepository.pollMessages(currentAccount) }.getOrNull()
      if (outcome != null) {
        val updatedMessages =
          if (outcome.notModified) currentAccount.messages
          else outcome.messages + currentAccount.messages.filter { cur -> outcome.messages.none { it.id == cur.id } }

        currentAccount = currentAccount.copy(
          messages = updatedMessages,
          etag = outcome.newEtag ?: currentAccount.etag,
        )

        val otp = currentAccount.messages.firstOrNull { !it.extractedOtp.isNullOrBlank() }?.extractedOtp
        if (!otp.isNullOrBlank()) {
          return otp
        }
      }

      delay(delayMs)
    }
    return null
  }

  private fun createIsolatedSession(): IsolatedMuseClient {
    val inMemoryCookieJar = InMemoryCookieJar()
    val waterfallId = UUID.randomUUID().toString()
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

    return IsolatedMuseClient(client, inMemoryCookieJar, waterfallId, json, jsonMediaType)
  }

  private class InMemoryCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
      synchronized(this.cookies) {
        this.cookies.removeAll { existing -> cookies.any { it.name == existing.name && it.matches(url) } }
        this.cookies.addAll(cookies)
      }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
      synchronized(cookies) {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        return cookies.filter { it.matches(url) }
      }
    }

    fun getCookieValue(name: String): String? {
      synchronized(cookies) {
        return cookies.firstOrNull { it.name == name }?.value
      }
    }
  }

  private class IsolatedMuseClient(
    private val client: OkHttpClient,
    private val cookieJar: InMemoryCookieJar,
    private val waterfallId: String,
    private val json: Json,
    private val jsonMediaType: okhttp3.MediaType,
  ) {
    data class SimpleOutcome(
      val isSuccess: Boolean,
      val errorMessage: String? = null,
      val needsCompletion: Boolean = false,
      val tosVersion: String? = null,
      val status: String? = null,
    )

    data class InitOutcome(val csrfToken: String)

    suspend fun initSession(): InitOutcome = withContext(Dispatchers.IO) {
      // 1. Visit landing page
      val landingReq =
        Request.Builder()
          .url("https://muse.ai/")
          .get()
          .header(
            "Accept",
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
          )
          .build()
      runCatching { client.newCall(landingReq).execute().close() }

      // 2. Seed auth.meta.com datr cookie if missing
      if (cookieJar.getCookieValue("datr").isNullOrBlank()) {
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
          .build()

      var csrf = ""
      runCatching {
        client.newCall(restartReq).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
          csrf = obj?.get("csrf_token")?.jsonPrimitive?.content ?: ""
        }
      }

      if (csrf.isBlank()) {
        val cookieVal = cookieJar.getCookieValue("hatch_native_auth_csrf")
        csrf = cookieVal?.substringBefore(".") ?: ""
      }

      if (csrf.isNotBlank()) {
        runCatching { client.newCall(Request.Builder().url("https://muse.ai/api/consent/status").get().build()).execute().close() }
        runCatching { client.newCall(Request.Builder().url("https://muse.ai/api/client-ip").get().build()).execute().close() }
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

      InitOutcome(csrf)
    }

    suspend fun sendOtp(email: String, csrfToken: String): SimpleOutcome = withContext(Dispatchers.IO) {
      val payload = """{"contact_point":${quoteJson(email)},"region":"US"}"""
      val req =
        Request.Builder()
          .url("https://muse.ai/api/auth/native/send-otp")
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .header("x-hatch-csrf-token", csrfToken)
          .build()

      try {
        client.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            val errMsg = runCatching { json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.content }.getOrNull()
            return@use SimpleOutcome(isSuccess = false, errorMessage = errMsg ?: "HTTP ${resp.code}: $body")
          }
          SimpleOutcome(isSuccess = true)
        }
      } catch (e: Throwable) {
        SimpleOutcome(isSuccess = false, errorMessage = e.message ?: e.toString())
      }
    }

    suspend fun confirmOtp(otp: String, csrfToken: String): SimpleOutcome = withContext(Dispatchers.IO) {
      val payload =
        """{"otp_code":${quoteJson(otp)},"remember_device":true,"supports_muse_link_transparency":true,"security_key_related_origins":true}"""
      val req =
        Request.Builder()
          .url("https://muse.ai/api/auth/native/confirm-otp")
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .header("x-hatch-csrf-token", csrfToken)
          .build()

      try {
        client.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            val errMsg = runCatching { json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.content }.getOrNull()
            return@use SimpleOutcome(isSuccess = false, errorMessage = errMsg ?: "HTTP ${resp.code}: $body")
          }
          val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
          val regState = obj?.get("registration_state")?.jsonPrimitive?.content
          val needsComp = regState == "completion_required"
          val tos = obj?.get("pending_tos")?.jsonObject?.get("content_version")?.jsonPrimitive?.content
          if (needsComp) {
            postCaaEvents(
              listOf(
                CaaEventItem(
                  table = "caa_acquisition_client_events_rl",
                  eventName = "registration_flow_state",
                  state = "birthday_start",
                  eventCategory = "registration_funnel",
                  eventStep = "birthday",
                  eventFlow = "ntm",
                  entryPoint = "login_home",
                  waterfallId = waterfallId,
                )
              )
            )
          }
          SimpleOutcome(isSuccess = true, needsCompletion = needsComp, tosVersion = tos)
        }
      } catch (e: Throwable) {
        SimpleOutcome(isSuccess = false, errorMessage = e.message ?: e.toString())
      }
    }

    suspend fun completeRegistration(
      firstName: String,
      lastName: String,
      tosVersion: String,
      csrfToken: String,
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
        """{"date_of_birth":"1997-06-15","first_name":${quoteJson(firstName)},"last_name":${quoteJson(lastName)},"tos_content_version":${quoteJson(tosVersion)},"remember_device":true}"""
      val req =
        Request.Builder()
          .url("https://muse.ai/api/auth/native/register-completion")
          .post(payload.toRequestBody(jsonMediaType))
          .header("Content-Type", "application/json")
          .header("x-hatch-csrf-token", csrfToken)
          .build()

      try {
        client.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            if (body.contains("registrationBlocked", ignoreCase = true)) {
              return@use SimpleOutcome(
                isSuccess = false,
                errorMessage = "Meta WAF blocked registration (HTTP ${resp.code} registrationBlocked). Turn off VPN / switch off datacenter IP and retry.",
              )
            }
            val errMsg = runCatching { json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.content }.getOrNull()
            return@use SimpleOutcome(isSuccess = false, errorMessage = errMsg ?: "HTTP ${resp.code}: $body")
          }
          SimpleOutcome(isSuccess = true)
        }
      } catch (e: Throwable) {
        SimpleOutcome(isSuccess = false, errorMessage = e.message ?: e.toString())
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
            obj?.get("error")?.jsonPrimitive?.content
              ?: obj?.get("message")?.jsonPrimitive?.content
              ?: "HTTP ${resp.code}: $body"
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
    private const val BROWSER_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
  }
}
