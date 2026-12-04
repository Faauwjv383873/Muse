package com.example.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TosClausePart(
  val text: String = "",
  val token: String? = null,
)

@Serializable
data class TosDocumentLink(
  val label: String = "",
  val url: String = "",
)

@Serializable
data class TosGroup(
  val token: String = "",
  val kind: String = "",
  val title: String = "",
  val body: String? = null,
  val documents: List<TosDocumentLink> = emptyList(),
)

@Serializable
data class TosInfo(
  val clause: List<TosClausePart> = emptyList(),
  val groups: List<TosGroup> = emptyList(),
  @SerialName("content_version") val contentVersion: String? = null,
)

@Serializable
data class RestartAuthResponse(
  @SerialName("csrf_token") val csrfToken: String? = null,
  @SerialName("flow_state") val flowState: String? = null,
  val tos: TosInfo? = null,
)

@Serializable
data class SendOtpRequest(
  @SerialName("contact_point") val contactPoint: String,
  val region: String = "US",
)

@Serializable
data class SendOtpResponse(
  @SerialName("registration_state") val registrationState: String? = null,
  @SerialName("password_login_available") val passwordLoginAvailable: Boolean? = null,
  val flow: String? = null,
  @SerialName("has_muse_account") val hasMuseAccount: Boolean? = null,
)

@Serializable
data class ConfirmOtpRequest(
  @SerialName("otp_code") val otpCode: String,
  @SerialName("remember_device") val rememberDevice: Boolean = true,
  @SerialName("supports_muse_link_transparency") val supportsMuseLinkTransparency: Boolean = true,
  @SerialName("security_key_related_origins") val securityKeyRelatedOrigins: Boolean = true,
)

@Serializable
data class AuthMetaSession(
  @SerialName("frl_access_token") val frlAccessToken: String? = null,
  @SerialName("frl_account_id") val frlAccountId: String? = null,
)

@Serializable
data class AccountProfileInfo(
  val platform: String? = null,
  @SerialName("display_name") val displayName: String = "",
  @SerialName("profile_pic_url") val profilePicUrl: String? = null,
)

@Serializable
data class SelectableAccount(
  @SerialName("account_id") val accountId: String = "",
  val profiles: List<AccountProfileInfo> = emptyList(),
  @SerialName("account_status") val accountStatus: String? = null,
)

@Serializable
data class ConfirmOtpResponse(
  @SerialName("redirect_to") val redirectTo: String? = null,
  @SerialName("auth_meta_session") val authMetaSession: AuthMetaSession? = null,
  @SerialName("registration_state") val registrationState: String? = null,
  @SerialName("requires_name") val requiresName: Boolean? = null,
  @SerialName("masked_contact") val maskedContact: String? = null,
  val tos: TosInfo? = null,
  val accounts: List<SelectableAccount> = emptyList(),
  @SerialName("muse_link_transparency") val museLinkTransparency: Boolean? = null,
  @SerialName("show_muse_transparency") val showMuseTransparency: Boolean? = null,
)

@Serializable
data class SelectAccountRequest(
  @SerialName("account_id") val accountId: String,
  @SerialName("remember_device") val rememberDevice: Boolean = true,
)

@Serializable
data class RegisterCompletionRequest(
  @SerialName("date_of_birth") val dateOfBirth: String,
  @SerialName("first_name") val firstName: String,
  @SerialName("last_name") val lastName: String,
  @SerialName("tos_content_version") val tosContentVersion: String,
  @SerialName("remember_device") val rememberDevice: Boolean = true,
)

@Serializable
data class CaaEventItem(
  val table: String,
  @SerialName("event_name") val eventName: String,
  val state: String? = null,
  @SerialName("event_category") val eventCategory: String,
  @SerialName("event_flow") val eventFlow: String,
  @SerialName("event_step") val eventStep: String,
  @SerialName("entry_point") val entryPoint: String? = null,
  @SerialName("contact_point_type") val contactPointType: String? = null,
  @SerialName("created_user_id") val createdUserId: String? = null,
  @SerialName("logged_in_identifier") val loggedInIdentifier: String? = null,
  @SerialName("extra_client_data") val extraClientData: Map<String, String> = mapOf("is_native" to "1"),
  @SerialName("waterfall_id") val waterfallId: String,
  @SerialName("client_time_ms") val clientTimeMs: Long = System.currentTimeMillis(),
)

@Serializable
data class CaaEventsBatchRequest(
  val events: List<CaaEventItem>,
)

@Serializable
data class VmWakeRequest(
  @SerialName("vm_id") val vmId: String,
  @SerialName("retry_count") val retryCount: Int = 0,
  @SerialName("connect_attempt_id") val connectAttemptId: String,
  @SerialName("wake_trigger") val wakeTrigger: String = "mount",
  @SerialName("open_id") val openId: String,
  @SerialName("away_ms") val awayMs: Long = 0,
)

@Serializable
data class MuseApiErrorDetail(
  val endpoint: String,
  val statusCode: Int?,
  val statusMessage: String,
  val rawBody: String,
)

data class PostLoginCallResult(
  val label: String,
  val method: String,
  val endpoint: String,
  val statusCode: Int? = null,
  val rawBody: String? = null,
  val errorMessage: String? = null,
  val isLoading: Boolean = false,
) {
  val isSuccess: Boolean
    get() = statusCode != null && statusCode in 200..299 && errorMessage == null
}

sealed interface ApiCallOutcome<out T> {
  data class Success<T>(val data: T, val statusCode: Int, val rawBody: String) : ApiCallOutcome<T>

  data class Failure(val error: MuseApiErrorDetail) : ApiCallOutcome<Nothing>
}
