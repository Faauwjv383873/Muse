package com.example.ui

import android.app.Application
import android.webkit.CookieManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.network.ApiCallOutcome
import com.example.network.ConfirmOtpResponse
import com.example.network.HttpInspectorEntry
import com.example.network.MuseApiErrorDetail
import com.example.network.MuseAuthRepository
import com.example.network.PostLoginCallResult
import com.example.network.SelectableAccount
import com.example.network.SendOtpResponse
import com.example.network.StoredCookie
import com.example.network.TosInfo
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class InitPhase {
  IDLE,
  INITIALIZING,
  READY,
  NO_CSRF,
  FAILED,
}

enum class AuthStage {
  EMAIL,
  OTP,
  ACCOUNT_SELECTION,
  REGISTER_COMPLETION,
  OIDC,
  DASHBOARD,
}

sealed interface AuthNavEvent {
  data object ToEmail : AuthNavEvent

  data class ToOtp(val email: String) : AuthNavEvent

  data object ToAccountSelection : AuthNavEvent

  data object ToRegisterCompletion : AuthNavEvent

  data object ToDashboard : AuthNavEvent
}

data class AuthUiState(
  val initPhase: InitPhase = InitPhase.IDLE,
  val activeStage: AuthStage = AuthStage.EMAIL,
  val waterfallId: String = "",
  val csrfToken: String? = null,
  val email: String = "",
  val region: String = "US",
  val otpCode: String = "",
  val rememberDevice: Boolean = true,
  val firstName: String = "",
  val lastName: String = "",
  val dateOfBirth: String = "",
  val sendOtpResponse: SendOtpResponse? = null,
  val confirmOtpResponse: ConfirmOtpResponse? = null,
  val selectableAccounts: List<SelectableAccount> = emptyList(),
  val selectedAccountId: String? = null,
  val museLinkTransparency: Boolean = false,
  val showMuseTransparency: Boolean = false,
  val pendingTos: TosInfo? = null,
  val requiresName: Boolean = true,
  val maskedContact: String? = null,
  val frlAccountId: String? = null,
  val oidcFinalUrl: String? = null,
  val oidcFinalStatusCode: Int? = null,
  val isAccessWaitlist: Boolean = false,
  val postLoginResults: List<PostLoginCallResult> = emptyList(),
  val isLoading: Boolean = false,
  val loadingLabel: String? = null,
  val activeError: MuseApiErrorDetail? = null,
  val hasRestoredSession: Boolean = false,
  val showWebAuthDialog: Boolean = false,
)

class AuthViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = MuseAuthRepository(application)
  val authRepository: MuseAuthRepository
    get() = repository

  val cookies: StateFlow<List<StoredCookie>> = repository.cookiesFlow
  val inspectorEntries: StateFlow<List<HttpInspectorEntry>> = repository.inspectorEntriesFlow

  private val _uiState = MutableStateFlow(AuthUiState())
  val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

  private val _navEvents = MutableSharedFlow<AuthNavEvent>(extraBufferCapacity = 4)
  val navEvents: SharedFlow<AuthNavEvent> = _navEvents.asSharedFlow()

  init {
    bootstrapInitialState()
  }

  private fun bootstrapInitialState() {
    if (!repository.hasActiveSessionCookie()) {
      runCatching {
        val cm = CookieManager.getInstance()
        cm.getCookie("https://muse.ai")?.let { raw ->
          repository.cookieJar.importRawCookieHeader("muse.ai", raw)
        }
        cm.getCookie("https://auth.meta.com")?.let { raw ->
          repository.cookieJar.importRawCookieHeader("auth.meta.com", raw)
        }
      }
    }

    val savedAccountId = repository.getSavedFrlAccountId()
    val savedEmail = repository.getSavedEmail()
    val hasSessCookie = repository.hasActiveSessionCookie()
    val existingCsrf = repository.resolveActiveCsrfToken()

    _uiState.update {
      it.copy(
        waterfallId = repository.getWaterfallId(),
        csrfToken = existingCsrf,
        email = savedEmail,
        frlAccountId = savedAccountId,
        hasRestoredSession = hasSessCookie,
        activeStage =
          if (hasSessCookie) AuthStage.DASHBOARD
          else AuthStage.EMAIL,
      )
    }

    if (hasSessCookie) {
      _uiState.update { it.copy(initPhase = InitPhase.READY) }
      _navEvents.tryEmit(AuthNavEvent.ToDashboard)
    } else {
      initializeSession()
    }
  }

  fun initializeSession() {
    if (_uiState.value.initPhase == InitPhase.INITIALIZING) return
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          initPhase = InitPhase.INITIALIZING,
          activeError = null,
        )
      }
      when (val result = repository.initializeSession()) {
        is ApiCallOutcome.Success -> {
          val token = repository.resolveActiveCsrfToken() ?: result.data.csrfToken
          _uiState.update {
            it.copy(
              initPhase = if (!token.isNullOrBlank()) InitPhase.READY else InitPhase.NO_CSRF,
              csrfToken = token,
              pendingTos = result.data.tos ?: it.pendingTos,
              waterfallId = repository.getWaterfallId(),
            )
          }
        }
        is ApiCallOutcome.Failure -> {
          _uiState.update {
            it.copy(
              initPhase = InitPhase.FAILED,
              csrfToken = repository.resolveActiveCsrfToken(),
              activeError = result.error,
            )
          }
        }
      }
    }
  }

  fun onEmailChanged(newEmail: String) {
    _uiState.update { it.copy(email = newEmail, activeError = null) }
  }

  fun onRegionSelected(newRegion: String) {
    _uiState.update { it.copy(region = newRegion) }
  }

  fun onOtpChanged(newOtp: String) {
    val digitsOnly = newOtp.filter { it.isDigit() }.take(6)
    _uiState.update { it.copy(otpCode = digitsOnly, activeError = null) }
  }

  fun onRememberDeviceChanged(remember: Boolean) {
    _uiState.update { it.copy(rememberDevice = remember) }
  }

  fun onFirstNameChanged(value: String) {
    _uiState.update { it.copy(firstName = value, activeError = null) }
  }

  fun onLastNameChanged(value: String) {
    _uiState.update { it.copy(lastName = value, activeError = null) }
  }

  fun onDateOfBirthChanged(value: String) {
    _uiState.update { it.copy(dateOfBirth = value, activeError = null) }
  }

  fun clearError() {
    _uiState.update { it.copy(activeError = null) }
  }

  fun clearInspectorLogs() {
    repository.clearInspectorLogs()
  }

  fun sendOtp() {
    val email = _uiState.value.email.trim()
    if (email.isEmpty() || !email.contains("@")) {
      _uiState.update {
        it.copy(
          activeError =
            MuseApiErrorDetail(
              endpoint = "Client Validation",
              statusCode = null,
              statusMessage = "Invalid Email",
              rawBody = "Please enter a valid email address before requesting an OTP.",
            )
        )
      }
      return
    }

    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isLoading = true,
          loadingLabel = "Sending OTP via /api/auth/native/send-otp…",
          activeError = null,
        )
      }

      when (val outcome = repository.sendOtp(email, _uiState.value.region)) {
        is ApiCallOutcome.Success -> {
          _uiState.update {
            it.copy(
              isLoading = false,
              loadingLabel = null,
              csrfToken = repository.resolveActiveCsrfToken() ?: it.csrfToken,
              sendOtpResponse = outcome.data,
              otpCode = "",
              activeStage = AuthStage.OTP,
              initPhase = InitPhase.READY,
            )
          }
          _navEvents.tryEmit(AuthNavEvent.ToOtp(email))
        }
        is ApiCallOutcome.Failure -> {
          _uiState.update {
            it.copy(
              isLoading = false,
              loadingLabel = null,
              csrfToken = repository.resolveActiveCsrfToken() ?: it.csrfToken,
              activeError = outcome.error,
            )
          }
        }
      }
    }
  }

  fun resendOtp() {
    sendOtp()
  }

  fun returnToEmailStage() {
    _uiState.update {
      it.copy(
        activeStage = AuthStage.EMAIL,
        otpCode = "",
        activeError = null,
      )
    }
    _navEvents.tryEmit(AuthNavEvent.ToEmail)
  }

  fun confirmOtpAndBootstrap() {
    val otp = _uiState.value.otpCode.trim()
    if (otp.length != 6) {
      _uiState.update {
        it.copy(
          activeError =
            MuseApiErrorDetail(
              endpoint = "Client Validation",
              statusCode = null,
              statusMessage = "Incomplete Code",
              rawBody = "Enter all 6 digits from your muse.ai verification email.",
            )
        )
      }
      return
    }

    val isRegister = _uiState.value.sendOtpResponse?.flow == "register"

    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isLoading = true,
          loadingLabel = "Confirming 6-digit OTP…",
          activeError = null,
        )
      }

      when (val confirmOutcome = repository.confirmOtp(otp, _uiState.value.rememberDevice, isRegister)) {
        is ApiCallOutcome.Failure -> {
          _uiState.update {
            it.copy(
              isLoading = false,
              loadingLabel = null,
              activeError = confirmOutcome.error,
            )
          }
        }
        is ApiCallOutcome.Success -> {
          handlePostOtpConfirmation(
            data = confirmOutcome.data,
            rawBody = confirmOutcome.rawBody,
            statusCode = confirmOutcome.statusCode,
            sourceEndpoint = "/api/auth/native/confirm-otp",
          )
        }
      }
    }
  }

  fun selectAccount(accountId: String) {
    if (_uiState.value.isLoading) return
    val remember = _uiState.value.rememberDevice
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isLoading = true,
          selectedAccountId = accountId,
          loadingLabel = "Selecting account via /api/auth/native/select-account…",
          activeError = null,
        )
      }

      when (val outcome = repository.selectAccount(accountId = accountId, rememberDevice = remember)) {
        is ApiCallOutcome.Failure -> {
          _uiState.update {
            it.copy(
              isLoading = false,
              selectedAccountId = null,
              loadingLabel = null,
              activeError = outcome.error,
            )
          }
        }
        is ApiCallOutcome.Success -> {
          handlePostOtpConfirmation(
            data = outcome.data,
            rawBody = outcome.rawBody,
            statusCode = outcome.statusCode,
            sourceEndpoint = "/api/auth/native/select-account",
          )
        }
      }
    }
  }

  private suspend fun handlePostOtpConfirmation(
    data: ConfirmOtpResponse,
    rawBody: String,
    statusCode: Int,
    sourceEndpoint: String,
  ) {
    when {
      data.registrationState == "account_selection_required" && data.accounts.isNotEmpty() -> {
        _uiState.update {
          it.copy(
            isLoading = false,
            loadingLabel = null,
            confirmOtpResponse = data,
            selectableAccounts = data.accounts,
            selectedAccountId = data.accounts.firstOrNull()?.accountId,
            museLinkTransparency = data.museLinkTransparency == true,
            showMuseTransparency = data.showMuseTransparency == true,
            activeStage = AuthStage.ACCOUNT_SELECTION,
          )
        }
        _navEvents.tryEmit(AuthNavEvent.ToAccountSelection)
      }
      data.registrationState == "completion_required" -> {
        val emailParts =
          _uiState.value.email
            .substringBefore('@')
            .replace(Regex("[^a-zA-Z]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        val defaultFirst = emailParts.firstOrNull()?.replaceFirstChar { it.uppercase() }?.ifBlank { "Alex" } ?: "Alex"
        val defaultLast = if (emailParts.size > 1) emailParts[1].replaceFirstChar { it.uppercase() } else "User"

        _uiState.update {
          it.copy(
            isLoading = false,
            loadingLabel = null,
            confirmOtpResponse = data,
            pendingTos = data.tos ?: it.pendingTos,
            requiresName = true,
            firstName = if (it.firstName.isBlank()) defaultFirst else it.firstName,
            lastName = if (it.lastName.isBlank()) defaultLast else it.lastName,
            dateOfBirth = if (it.dateOfBirth.isBlank()) "2000-01-01" else it.dateOfBirth,
            maskedContact = data.maskedContact,
            activeStage = AuthStage.REGISTER_COMPLETION,
          )
        }
        _navEvents.tryEmit(AuthNavEvent.ToRegisterCompletion)
      }
      !data.authMetaSession?.frlAccessToken.isNullOrBlank() ||
        !repository.cookieJar.getCookieValue("hatch_sess", "muse.ai").isNullOrBlank() -> {
        proceedToMetaOidc(data)
      }
      else -> {
        _uiState.update {
          it.copy(
            isLoading = false,
            loadingLabel = null,
            confirmOtpResponse = data,
            activeError =
              MuseApiErrorDetail(
                endpoint = "https://muse.ai$sourceEndpoint",
                statusCode = statusCode,
                statusMessage =
                  "Unsupported registration_state: ${data.registrationState ?: "missing_session"}",
                rawBody = rawBody,
              ),
          )
        }
      }
    }
  }

  fun submitRegistrationCompletion() {
    val state = _uiState.value
    val first = state.firstName.trim()
    val last = state.lastName.trim()
    val dob = state.dateOfBirth.trim()

    val derivedFirst =
      if (first.isNotBlank()) first
      else {
        state.email
          .substringBefore('@')
          .replace(Regex("[^a-zA-Z]"), " ")
          .trim()
          .split(Regex("\\s+"))
          .firstOrNull()
          ?.replaceFirstChar { it.uppercase() }
          ?.ifBlank { "Alex" } ?: "Alex"
      }
    val derivedLast = if (last.isNotBlank()) last else "User"

    if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(dob)) {
      _uiState.update {
        it.copy(
          activeError =
            MuseApiErrorDetail(
              endpoint = "Client Validation",
              statusCode = null,
              statusMessage = "Invalid Date of Birth",
              rawBody = "Use YYYY-MM-DD format (for example: 2000-01-01) or tap the calendar to select a date.",
            )
        )
      }
      return
    }

    val birthYear = dob.substringBefore("-").toIntOrNull() ?: 2000
    val currentYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    if (currentYear - birthYear < 18) {
      _uiState.update {
        it.copy(
          activeError =
            MuseApiErrorDetail(
              endpoint = "Client Validation",
              statusCode = null,
              statusMessage = "বয়সের শর্ত (18+ Required)",
              rawBody = "Meta & Muse-এ অ্যাকাউন্ট তৈরি করতে বয়স অবশ্যই কমপক্ষে ১৮ বছর হতে হবে। অনুগ্রহ করে ১৮+ জন্মতারিখ সিলেক্ট করুন (যেমন: 2000-01-01)।",
            )
        )
      }
      return
    }

    val tosVersion =
      state.pendingTos?.contentVersion
        ?: "ntm_create_account:default_v1_meta_account_v3+docs_v2"

    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isLoading = true,
          loadingLabel = "Completing account registration…",
          activeError = null,
        )
      }

      when (
        val outcome =
          repository.completeRegistration(
            firstName = derivedFirst,
            lastName = derivedLast,
            dateOfBirth = dob,
            tosContentVersion = tosVersion,
            rememberDevice = state.rememberDevice,
          )
      ) {
        is ApiCallOutcome.Failure -> {
          val isRegBlocked = outcome.error.rawBody.contains("registrationBlocked", ignoreCase = true)
          val enhancedError =
            if (isRegBlocked) {
              outcome.error.copy(
                statusMessage = "Registration Blocked (18+ or VPN Flagged)",
                rawBody =
                  "${outcome.error.rawBody}\n\n⚠️ Meta blocked this registration attempt. Typical reasons:\n" +
                    "1. Age under 18 years old.\n" +
                    "2. Active VPN or datacenter IP flagged by Meta WAF.\n\n" +
                    "Recommendation: Ensure birth date is 18+ (e.g. 2000-01-01), disconnect or change your VPN server location, and tap 'Change Email' to restart cleanly.",
              )
            } else {
              outcome.error
            }
          _uiState.update {
            it.copy(
              isLoading = false,
              loadingLabel = null,
              activeError = enhancedError,
            )
          }
        }
        is ApiCallOutcome.Success -> {
          proceedToMetaOidc(outcome.data)
        }
      }
    }
  }

  private suspend fun proceedToMetaOidc(sessionData: ConfirmOtpResponse) {
    val frlToken = sessionData.authMetaSession?.frlAccessToken
    val frlAccountId = sessionData.authMetaSession?.frlAccountId

    _uiState.update {
      it.copy(
        confirmOtpResponse = sessionData,
        frlAccountId = frlAccountId ?: it.frlAccountId,
        csrfToken = repository.resolveActiveCsrfToken() ?: it.csrfToken,
        activeStage = AuthStage.OIDC,
        loadingLabel = "Bootstrapping Meta OIDC session (auth.meta.com)…",
      )
    }

    if (!frlToken.isNullOrBlank()) {
      when (val oidcOutcome = repository.bootstrapMetaSession(frlToken)) {
        is ApiCallOutcome.Success -> {
          val bootstrap = oidcOutcome.data
          val hasSess = repository.hasActiveSessionCookie()
          val isLoggedOutRedirect = bootstrap.finalUrl.contains("/oidc/logged-out", ignoreCase = true)
          if (hasSess && !isLoggedOutRedirect) {
            _uiState.update {
              it.copy(
                oidcFinalStatusCode = bootstrap.statusCode,
                oidcFinalUrl = bootstrap.finalUrl,
                isAccessWaitlist = bootstrap.isAccessWaitlist,
                activeStage = AuthStage.DASHBOARD,
                isLoading = false,
                loadingLabel = null,
              )
            }
            _navEvents.tryEmit(AuthNavEvent.ToDashboard)
            runPostLoginPipeline()
          } else {
            onSessionExpired(
              "Meta OIDC callback completed without an active muse.ai session cookie (hatch_sess missing; final URL: ${bootstrap.finalUrl})."
            )
          }
        }
        is ApiCallOutcome.Failure -> {
          if (repository.hasActiveSessionCookie()) {
            _uiState.update {
              it.copy(
                activeStage = AuthStage.DASHBOARD,
                isLoading = false,
                loadingLabel = null,
              )
            }
            _navEvents.tryEmit(AuthNavEvent.ToDashboard)
            runPostLoginPipeline()
          } else {
            _uiState.update {
              it.copy(
                isLoading = false,
                loadingLabel = null,
                activeError = oidcOutcome.error,
              )
            }
          }
        }
      }
    } else if (repository.hasActiveSessionCookie()) {
      _uiState.update {
        it.copy(
          activeStage = AuthStage.DASHBOARD,
          isLoading = false,
          loadingLabel = null,
        )
      }
      _navEvents.tryEmit(AuthNavEvent.ToDashboard)
      runPostLoginPipeline()
    } else {
      onSessionExpired("No frl_access_token or active muse.ai session cookie (hatch_sess) found.")
    }
  }

  fun runPostLoginPipeline() {
    viewModelScope.launch {
      val initialPlaceholders =
        listOf(
          PostLoginCallResult("Consent Status", "GET", "https://muse.ai/api/consent/status", isLoading = true),
          PostLoginCallResult("Save Account", "POST", "https://muse.ai/api/auth/save-account", isLoading = true),
          PostLoginCallResult("Auth Check", "POST", "https://muse.ai/api/auth/check", isLoading = true),
          PostLoginCallResult("Stateful Sharing", "POST", "https://muse.ai/api/hatch/stateful-sharing", isLoading = true),
          PostLoginCallResult("VM Wake", "POST", "https://muse.ai/api/hatch/vm/wake", isLoading = true),
        )
      _uiState.update { it.copy(postLoginResults = initialPlaceholders) }

      val results =
        listOf(
          async { repository.fetchConsentStatus() },
          async { repository.saveAccount() },
          async { repository.checkAuthAdmission() },
          async { repository.statefulSharing() },
          async { repository.wakeVm() },
        ).awaitAll()

      val authCheckResult = results.firstOrNull { it.label == "Auth Check" }
      val rawAuthBody = authCheckResult?.rawBody.orEmpty()
      val isSessionInvalidated =
        authCheckResult?.statusCode == 401 ||
          rawAuthBody.contains("\"reason\":\"session\"", ignoreCase = true) ||
          rawAuthBody.contains("Authentication required", ignoreCase = true) ||
          !repository.hasActiveSessionCookie()

      if (isSessionInvalidated) {
        _uiState.update { it.copy(postLoginResults = results) }
        onSessionExpired(
          "Muse session expired or rejected by server (HTTP ${authCheckResult?.statusCode ?: 401}).\n${rawAuthBody.take(300)}"
        )
        return@launch
      }

      val isWaitlistedOrBlocked =
        authCheckResult != null &&
          (authCheckResult.statusCode == 403 ||
            (rawAuthBody.contains("hatchAdmissionInvalidated", ignoreCase = true) &&
              !rawAuthBody.contains("\"reason\":\"session\"", ignoreCase = true)) ||
            rawAuthBody.contains("activation", ignoreCase = true))

      _uiState.update {
        it.copy(
          postLoginResults = results,
          isAccessWaitlist = isWaitlistedOrBlocked || it.isAccessWaitlist,
          csrfToken = repository.resolveActiveCsrfToken() ?: it.csrfToken,
        )
      }
    }
  }

  fun onSessionExpired(reason: String? = null) {
    runCatching {
      val cm = CookieManager.getInstance()
      cm.setCookie("https://muse.ai", "hatch_sess=; Path=/; Max-Age=0; Secure")
      cm.flush()
    }
    repository.invalidateMuseSessionCookies()
    val detailText =
      buildString {
        if (!reason.isNullOrBlank()) {
          appendLine(reason.trim())
          appendLine()
        }
        append("সেশন মেয়াদোত্তীর্ণ বা বাতিল হয়েছে (HTTP 401)। অনুগ্রহ করে পুনরায় ইমেইল দিয়ে লগইন করুন অথবা Browser Sign-Up ব্যবহার করুন।")
      }
    _uiState.update {
      it.copy(
        activeStage = AuthStage.EMAIL,
        hasRestoredSession = false,
        isAccessWaitlist = false,
        isLoading = false,
        loadingLabel = null,
        otpCode = "",
        activeError =
          MuseApiErrorDetail(
            endpoint = "https://muse.ai/api/auth/check",
            statusCode = 401,
            statusMessage = "Session Expired — Please Sign In Again",
            rawBody = detailText,
          ),
      )
    }
    _navEvents.tryEmit(AuthNavEvent.ToEmail)
    initializeSession()
  }

  fun openWebAuthDialog() {
    _uiState.update { it.copy(showWebAuthDialog = true, activeError = null) }
  }

  fun closeWebAuthDialog() {
    _uiState.update { it.copy(showWebAuthDialog = false) }
  }

  fun onWebViewSessionCaptured() {
    val cm = CookieManager.getInstance()
    cm.flush()
    cm.getCookie("https://muse.ai")?.let { raw ->
      repository.cookieJar.importRawCookieHeader("muse.ai", raw)
    }
    cm.getCookie("https://auth.meta.com")?.let { raw ->
      repository.cookieJar.importRawCookieHeader("auth.meta.com", raw)
    }

    val hasSess = repository.hasActiveSessionCookie()
    if (!hasSess) return

    _uiState.update {
      it.copy(
        showWebAuthDialog = false,
        hasRestoredSession = true,
        csrfToken = repository.resolveActiveCsrfToken() ?: it.csrfToken,
        activeStage = AuthStage.DASHBOARD,
        isLoading = false,
        loadingLabel = null,
        activeError = null,
      )
    }
    _navEvents.tryEmit(AuthNavEvent.ToDashboard)
    runPostLoginPipeline()
  }

  fun signOutAndReset() {
    runCatching {
      val cm = CookieManager.getInstance()
      cm.removeAllCookies(null)
      cm.flush()
    }
    repository.clearSession()
    _uiState.value =
      AuthUiState(
        waterfallId = repository.getWaterfallId(),
        activeStage = AuthStage.EMAIL,
      )
    _navEvents.tryEmit(AuthNavEvent.ToEmail)
    initializeSession()
  }
}
