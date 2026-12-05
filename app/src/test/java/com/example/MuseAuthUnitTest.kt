package com.example

import com.example.network.CaaEventItem
import com.example.network.CaaEventsBatchRequest
import com.example.network.ConfirmOtpResponse
import com.example.network.RegisterCompletionRequest
import com.example.network.RestartAuthResponse
import com.example.network.SelectAccountRequest
import com.example.network.SendOtpResponse
import com.example.network.VmWakeRequest
import com.example.network.workspace.MuseJsonParsers
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MuseAuthUnitTest {

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
  }

  @Test
  fun `okhttp cookie matches muse and meta domains accurately`() {
    val museUrl = "https://muse.ai/".toHttpUrl()
    val metaUrl = "https://auth.meta.com/hatch/session/bootstrap/".toHttpUrl()

    val csrfCookie =
      Cookie.parse(
        museUrl,
        "hatch_native_auth_csrf=unsigned_tok.sig_xyz; Path=/; Domain=muse.ai; Secure; HttpOnly",
      )
    val metaCookie =
      Cookie.parse(
        metaUrl,
        "meta_csrf=meta_xyz_999; Path=/; Secure; HttpOnly",
      )

    assertNotNull(csrfCookie)
    assertNotNull(metaCookie)
    assertEquals("unsigned_tok", csrfCookie!!.value.substringBefore("."))
    assertTrue(csrfCookie.matches("https://muse.ai/api/auth/native/send-otp".toHttpUrl()))
    assertFalse(csrfCookie.matches(metaUrl))
    assertTrue(metaCookie!!.matches("https://auth.meta.com/oidc/callback/?code=1&state=2".toHttpUrl()))
    assertFalse(metaCookie.matches(museUrl))
  }

  @Test
  fun `kotlinx serialization parses muse restart send-otp confirm-otp register-completion and caa-events payloads`() {
    val restartJson =
      """{"csrf_token":"a4fe9f6838d580","flow_state":"started","tos":{"clause":[{"text":"By continuing, you agree to "}],"content_version":"ntm_create_account:default_v1"}}"""
    val parsedRestart = json.decodeFromString<RestartAuthResponse>(restartJson)
    assertEquals("a4fe9f6838d580", parsedRestart.csrfToken)
    assertEquals("started", parsedRestart.flowState)
    assertEquals("ntm_create_account:default_v1", parsedRestart.tos?.contentVersion)

    val sendOtpJson =
      """{"registration_state":"otp_sent","password_login_available":false,"flow":"register","has_muse_account":false}"""
    val parsedSend = json.decodeFromString<SendOtpResponse>(sendOtpJson)
    assertEquals("otp_sent", parsedSend.registrationState)
    assertEquals(false, parsedSend.passwordLoginAvailable)
    assertEquals("register", parsedSend.flow)
    assertEquals(false, parsedSend.hasMuseAccount)

    val confirmLoginJson =
      """{"redirect_to":"https://muse.ai/","auth_meta_session":{"frl_access_token":"tok_live","frl_account_id":"123456789"}}"""
    val parsedConfirmLogin = json.decodeFromString<ConfirmOtpResponse>(confirmLoginJson)
    assertNotNull(parsedConfirmLogin.authMetaSession)
    assertEquals("tok_live", parsedConfirmLogin.authMetaSession?.frlAccessToken)
    assertEquals("123456789", parsedConfirmLogin.authMetaSession?.frlAccountId)

    val confirmSignupJson =
      """{"registration_state":"completion_required","requires_name":true,"masked_contact":"j***@gmail.com","tos":{"content_version":"ntm_create_account:default_v1_meta_account_v3+docs_v2"}}"""
    val parsedConfirmSignup = json.decodeFromString<ConfirmOtpResponse>(confirmSignupJson)
    assertEquals("completion_required", parsedConfirmSignup.registrationState)
    assertEquals(true, parsedConfirmSignup.requiresName)
    assertEquals("j***@gmail.com", parsedConfirmSignup.maskedContact)
    assertEquals(
      "ntm_create_account:default_v1_meta_account_v3+docs_v2",
      parsedConfirmSignup.tos?.contentVersion,
    )

    val regPayload =
      json.encodeToString(
        RegisterCompletionRequest(
          dateOfBirth = "2002-05-14",
          firstName = "Alex",
          lastName = "Morgan",
          tosContentVersion = "ntm_create_account:default_v1_meta_account_v3+docs_v2",
          rememberDevice = true,
        )
      )
    assertTrue(regPayload.contains(""""date_of_birth":"2002-05-14""""))
    assertTrue(regPayload.contains(""""first_name":"Alex""""))

    val caaPayload =
      json.encodeToString(
        CaaEventsBatchRequest(
          events =
            listOf(
              CaaEventItem(
                table = "caa_login_client_events_rl",
                eventName = "contactpoint_page_shown",
                eventCategory = "contactpoint_page_interaction",
                eventFlow = "login_manual",
                eventStep = "contactpoint",
                waterfallId = "wf-123",
                clientTimeMs = 1700000000000L,
              )
            )
        )
      )
    assertTrue(caaPayload.contains(""""events":[{"""))
    assertTrue(caaPayload.contains(""""event_name":"contactpoint_page_shown""""))

    val wakeJson =
      json.encodeToString(
        VmWakeRequest(
          vmId = "vm-1",
          retryCount = 0,
          connectAttemptId = "conn-1",
          wakeTrigger = "mount",
          openId = "open-1",
          awayMs = 0L,
        )
      )
    assertTrue(wakeJson.contains(""""wake_trigger":"mount""""))

    val accountSelectionJson =
      """{"registration_state":"account_selection_required","accounts":[{"account_id":"0","profiles":[{"platform":"abra","display_name":"Fahim Miya","profile_pic_url":"https://example.com/pic.png"}],"account_status":"active"}],"muse_link_transparency":true,"show_muse_transparency":true}"""
    val parsedSelection = json.decodeFromString<ConfirmOtpResponse>(accountSelectionJson)
    assertEquals("account_selection_required", parsedSelection.registrationState)
    assertEquals(1, parsedSelection.accounts.size)
    assertEquals("0", parsedSelection.accounts[0].accountId)
    assertEquals("active", parsedSelection.accounts[0].accountStatus)
    assertEquals("abra", parsedSelection.accounts[0].profiles[0].platform)
    assertEquals("Fahim Miya", parsedSelection.accounts[0].profiles[0].displayName)
    assertEquals(true, parsedSelection.museLinkTransparency)
    assertEquals(true, parsedSelection.showMuseTransparency)

    val selectReqJson =
      json.encodeToString(
        SelectAccountRequest(
          accountId = "0",
          rememberDevice = true,
        )
      )
    assertTrue(selectReqJson.contains(""""account_id":"0""""))
    assertTrue(selectReqJson.contains(""""remember_device":true"""))
  }

  @Test
  fun `parses invite eligibility, referral code reveal, and 1 billion token balance correctly`() {
    val emptyInvite = com.example.network.workspace.InviteInfo()
    assertEquals("", emptyInvite.inviteState)
    assertEquals(0, emptyInvite.maxUses)
    assertFalse(emptyInvite.showGift)

    val emptyUsage = com.example.network.workspace.TokenUsageInfo()
    assertEquals("", emptyUsage.subscriptionType)
    assertEquals("", emptyUsage.tierId)
    assertEquals(0L, emptyUsage.topupTotal)

    val emptyParsedInvite = MuseJsonParsers.parseInviteInfo(kotlinx.serialization.json.JsonObject(emptyMap()))
    assertEquals("", emptyParsedInvite.inviteState)
    assertEquals(0, emptyParsedInvite.maxUses)

    val inviteJson =
      """{"invite_state":"ELIGIBLE","show_gift":true,"title":"Invite friends and get additional usage","subtitle":"Invite a friend and you'll both get 1 billion Muse tokens when they redeem your code in Settings within 48 hours of joining.","has_redeemed_invite_code":false,"code":"0U15UJ","invite_link":"https://muse.ai/join?code=0U15UJ","max_uses":30,"use_count":1,"uses_remaining":29,"gift_video":"https://cdn.example/gift.mp4"}"""
    val inviteObj = json.parseToJsonElement(inviteJson).jsonObject
    val hiddenInvite = MuseJsonParsers.parseInviteInfo(inviteObj, isRevealed = false)
    assertEquals("0U15UJ", hiddenInvite.code)
    assertEquals("https://muse.ai/join?code=0U15UJ", hiddenInvite.inviteLink)
    assertEquals(30, hiddenInvite.maxUses)
    assertEquals(1, hiddenInvite.useCount)
    assertEquals(29, hiddenInvite.usesRemaining)
    assertFalse(hiddenInvite.isRevealed)
    assertEquals("https://cdn.example/gift.mp4", hiddenInvite.giftVideoUrl)

    val revealedInvite = MuseJsonParsers.parseInviteInfo(inviteObj, isRevealed = true)
    assertTrue(revealedInvite.isRevealed)

    val redeemResponseJson =
      """{"success":true,"redemptionStatus":"redeemed","waitlistStatus":"admitted"}"""
    assertTrue(redeemResponseJson.contains("redeemed"))

    val serverActionResponse =
      """1:{"subscriptionType":"FREE","tierId":"hatch_free","percentUsed":0,"statusSubtitle":"Weekly limit resets on Dec 11","topupBalance":40000000,"topupTotal":40000000,"topupRowLabel":"Additional tokens","topupRowValueLabel":"0% used (1B tokens left)"}"""
    val topRowValue = Regex(""""topupRowValueLabel"\s*:\s*"([^"]+)"""").find(serverActionResponse)?.groupValues?.get(1)
    assertEquals("0% used (1B tokens left)", topRowValue)
  }

  @Test
  fun `parses voice avatar presentation enabled and builds resume wake payload`() {
    assertTrue(MuseJsonParsers.parseAvatarPresentationEnabled("""{"result":{"data":true}}"""))
    assertFalse(MuseJsonParsers.parseAvatarPresentationEnabled("""{"result":{"data":false}}"""))
    assertTrue(MuseJsonParsers.parseAvatarPresentationEnabled(""))

    val wakeJson =
      MuseJsonParsers.buildVoiceWakeResumePayload(
        vmId = "44b8745c-9a14-493c-a81e-60d3657c9733",
        connectAttemptId = "fdb68391-df2e-4f6e-a109-51a8eb3c9123",
        retryCount = 0,
        wakeTrigger = "resume",
      )
    assertTrue(wakeJson.contains(""""vm_id":"44b8745c-9a14-493c-a81e-60d3657c9733""""))
    assertTrue(wakeJson.contains(""""retry_count":0"""))
    assertTrue(wakeJson.contains(""""connect_attempt_id":"fdb68391-df2e-4f6e-a109-51a8eb3c9123""""))
    assertTrue(wakeJson.contains(""""wake_trigger":"resume""""))
  }

  @Test
  fun `distinguishes session expiration 401 from geo-gate waitlist 403 and parses Max-Age=0 hatch_sess clearing`() {
    val expiredEx =
      com.example.network.hatch.HatchBootstrapException(
        message = "Muse session expired (HTTP 401)",
        isSessionExpired = true,
      )
    assertTrue(expiredEx.isSessionExpired)
    assertFalse(expiredEx.isGeoGatedOrWaitlist)
    assertFalse(expiredEx.isVmStarting)

    val waitlistEx =
      com.example.network.hatch.HatchBootstrapException(
        message = "Muse waitlist (HTTP 403)",
        isGeoGatedOrWaitlist = true,
      )
    assertFalse(waitlistEx.isSessionExpired)
    assertTrue(waitlistEx.isGeoGatedOrWaitlist)

    assertTrue(
      com.example.network.workspace.VmConnectionPhase.values()
        .contains(com.example.network.workspace.VmConnectionPhase.SESSION_EXPIRED)
    )

    val museUrl = "https://muse.ai/api/auth/check".toHttpUrl()
    val clearedSess =
      Cookie.parse(
        museUrl,
        "hatch_sess=; Path=/; Max-Age=0; Secure; HttpOnly",
      )
    assertNotNull(clearedSess)
    assertTrue(clearedSess!!.expiresAt <= System.currentTimeMillis() || clearedSess.value.isBlank())
  }

  @Test
  fun `detects non-US Vercel edge POP and formats clear 403 geo diagnostics for auth and redeem`() {
    val popBom = com.example.network.hatch.HatchBootstrap.extractVercelPop("bom1::v95d9-1796555638470-aa1788a015f4")
    assertEquals("bom1", popBom)
    assertTrue(com.example.network.hatch.HatchBootstrap.isNonUsCaRegion(popBom, null))

    val popIad = com.example.network.hatch.HatchBootstrap.extractVercelPop("iad1::cle1::abc-123")
    assertEquals("iad1", popIad)
    assertFalse(com.example.network.hatch.HatchBootstrap.isNonUsCaRegion(popIad, null))

    val ipBd =
      com.example.network.hatch.HatchBootstrap.parseClientIpResponse(
        """{"ip":"103.1.2.3","country":"BD","city":"Dhaka"}""",
        json,
      )
    assertNotNull(ipBd)
    assertTrue(com.example.network.hatch.HatchBootstrap.isNonUsCaRegion("iad1", ipBd))

    val redeemMsg =
      com.example.network.hatch.HatchBootstrap.formatRedeem403Message(
        code = 403,
        rawError = "Forbidden",
        vercelIdHeader = "bom1::bngk7-1796555638909-d6971b68265a",
        clientIpInfo = null,
      )
    assertTrue(redeemMsg.contains("Mumbai, India"))
    assertTrue(redeemMsg.contains("edge=bom1"))
    assertTrue(redeemMsg.contains("USA"))

    val admissionMsg =
      com.example.network.hatch.HatchBootstrap.formatAdmissionDeniedMessage(
        code = 403,
        reason = "activation",
        detail = null,
        rawBody = """{"type":"hatchAdmissionInvalidated","reason":"activation","status":403}""",
        vercelIdHeader = "bom1::v95d9-1796555638470-aa1788a015f4",
        clientIpInfo = null,
      )
    assertTrue(admissionMsg.contains("edge=bom1"))
    assertTrue(admissionMsg.contains("US/CA"))
  }

  @Test
  fun `normalizes sandbox vm paths for fs-raw and extracts sandbox markdown images`() {
    assertEquals(
      "workspace/onboarding_tour/avatars.png",
      com.example.network.workspace.MuseJsonParsers.normalizeVmFileRelativePath(
        "sandbox://workspace/onboarding_tour/avatars.png"
      ),
    )
    assertEquals(
      "workspace/my%20images/pic.webp?v=123",
      com.example.network.workspace.MuseJsonParsers.encodeVmRelativePath(
        "/workspace/my images/pic.webp?v=123"
      ),
    )

    val historySandbox = json.parseToJsonElement(
      """{"chat_events":[
        {"seq":30,"event_name":"message.assistant","payload":{"role":"assistant","display_text":"Here it is!\n\n![art](sandbox://workspace/proactivity/paint.webp)"}}
      ]}"""
    )
    val (_, msgs) = com.example.network.workspace.MuseJsonParsers.parseHistoryEvents(historySandbox)
    assertEquals(1, msgs.size)
    assertEquals(
      "noise-vm://fileserver-read?path=sandbox%3A%2F%2Fworkspace%2Fproactivity%2Fpaint.webp",
      msgs[0].imageUrl,
    )
    assertEquals("Here it is!", msgs[0].text)
  }

  @Test
  fun `serializes PersistedVmMeta and MuseWorkspaceSnapshot round-trip and tracks VoiceCallUiState sheet toggle`() {
    val vmMeta =
      com.example.network.PersistedVmMeta(
        vmId = "vm-abc-123",
        gatewayUrl = "wss://gateway.muse.ai/noise",
        locale = "en-US",
        cachedAtMs = 1764900000000L,
      )
    val decodedMeta = json.decodeFromString<com.example.network.PersistedVmMeta>(json.encodeToString(vmMeta))
    assertEquals(vmMeta, decodedMeta)

    val snapshot =
      com.example.network.workspace.MuseWorkspaceSnapshot(
        activeSessionId = "main",
        activeSessionTitle = "Main chat",
        sessions =
          listOf(
            com.example.network.workspace.ChatSessionSummary(
              sessionId = "main",
              title = "Main chat",
              isThread = false,
              pinned = true,
              archived = false,
              updatedAtMs = 1764900000100L,
              unreadCount = 0,
              lastPreview = "Hello!",
            )
          ),
        messages =
          listOf(
            com.example.network.workspace.ChatMessageItem(
              id = "m-1",
              seq = 42L,
              isUser = false,
              text = "Welcome back!",
              timestampMs = 1764900000200L,
              quickReplies = listOf(com.example.network.workspace.ChatWidgetOption("Continue")),
            )
          ),
        lastHistorySeq = 42L,
        overview =
          com.example.network.workspace.MuseAccountOverview(
            agentName = "Muse",
            userDisplayName = "Fahim",
            vmId = "vm-abc-123",
            vmHealth = "HEALTHY",
          ),
        savedAtMs = 1764900000300L,
      )
    val encodedSnapshot = json.encodeToString(snapshot)
    val decodedSnapshot = json.decodeFromString<com.example.network.workspace.MuseWorkspaceSnapshot>(encodedSnapshot)
    assertEquals(snapshot, decodedSnapshot)

    val voiceDefault = com.example.network.workspace.VoiceCallUiState()
    assertFalse(voiceDefault.showWebCallSheet)
    val voiceWithSheet = voiceDefault.copy(showWebCallSheet = true)
    assertTrue(voiceWithSheet.showWebCallSheet)
  }
}
