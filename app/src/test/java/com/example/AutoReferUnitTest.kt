package com.example

import com.example.network.HttpInspectorStore
import com.example.network.autorefer.AutoReferEngine
import com.example.network.autorefer.AutoReferLogEntry
import com.example.network.autorefer.AutoReferMailMode
import com.example.network.autorefer.AutoReferStatus
import com.example.network.autorefer.AutoReferUiState
import com.example.network.autorefer.ReferralAttemptResult
import com.example.network.tempmail.TempMailRepository
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoReferUnitTest {

  @Test
  fun `AutoReferUiState computes progressFraction correctly`() {
    val initial = AutoReferUiState(targetCount = 5, completedCount = 0)
    assertEquals(0f, initial.progressFraction, 0.001f)
    assertFalse(initial.isRunning)
    assertEquals(AutoReferMailMode.AUTO, initial.mailMode)
    assertNull(initial.currentOtp)

    val halfDone =
      AutoReferUiState(
        targetCount = 4,
        completedCount = 2,
        status = AutoReferStatus.RUNNING,
        mailMode = AutoReferMailMode.RANDOM,
        currentOtp = "482910",
      )
    assertEquals(0.5f, halfDone.progressFraction, 0.001f)
    assertTrue(halfDone.isRunning)
    assertEquals(AutoReferMailMode.RANDOM, halfDone.mailMode)
    assertEquals("482910", halfDone.currentOtp)

    val allDone = AutoReferUiState(targetCount = 10, completedCount = 10, status = AutoReferStatus.COMPLETED)
    assertEquals(1.0f, allDone.progressFraction, 0.001f)
    assertFalse(allDone.isRunning)

    val zeroTarget = AutoReferUiState(targetCount = 0, completedCount = 0)
    assertEquals(0f, zeroTarget.progressFraction, 0.001f)
  }

  @Test
  fun `ReferralAttemptResult models success and failure accurately`() {
    val success = ReferralAttemptResult.Success(
      email = "user99@temp-mail.org",
      code = "MUSE-TOPUP",
      redemptionStatus = "BONUS_CREDITED",
      message = "Referral #1 successful!",
    )
    assertEquals("MUSE-TOPUP", success.code)
    assertEquals("BONUS_CREDITED", success.redemptionStatus)

    val failure = ReferralAttemptResult.Failure(
      email = "user99@temp-mail.org",
      code = "MUSE-TOPUP",
      step = "Confirm OTP",
      errorMessage = "OTP verification failed",
    )
    assertEquals("Confirm OTP", failure.step)
    assertEquals("OTP verification failed", failure.errorMessage)
  }

  @Test
  fun `AutoReferLogEntry correctly captures attempt outcome and timestamp`() {
    val log = AutoReferLogEntry(
      iterationIndex = 3,
      email = "alex@test.com",
      code = "REF123",
      isSuccess = true,
      message = "Redeemed successfully",
      redemptionStatus = "OK",
    )
    assertEquals(3, log.iterationIndex)
    assertTrue(log.isSuccess)
    assertEquals("REF123", log.code)
    assertTrue(log.timestampMs > 0L)
  }

  @Test
  fun `InMemoryCookieJar stores valid cookies and evicts expired or deleted cookies`() {
    val jar = AutoReferEngine.InMemoryCookieJar()
    val museUrl = "https://muse.ai/api/auth/check".toHttpUrl()

    val validSess = Cookie.parse(museUrl, "hatch_sess=session_abc_123; Path=/; Domain=muse.ai; Secure; HttpOnly")!!
    val csrfCookie = Cookie.parse(museUrl, "hatch_native_auth_csrf=tok123.sig; Path=/; Domain=muse.ai; Secure")!!
    jar.saveFromResponse(museUrl, listOf(validSess, csrfCookie))

    assertEquals("session_abc_123", jar.getCookieValue("hatch_sess", "muse.ai"))
    assertEquals("tok123.sig", jar.getCookieValue("hatch_native_auth_csrf", "muse.ai"))
    assertEquals(2, jar.loadForRequest(museUrl).size)

    // Max-Age=0 or "deleted" removes existing cookie cleanly
    val maxAgeZero = Cookie.parse(museUrl, "hatch_sess=; Path=/; Domain=muse.ai; Max-Age=0; Secure")!!
    val deletedVal = Cookie.parse(museUrl, "hatch_native_auth_csrf=deleted; Path=/; Domain=muse.ai; Secure")!!
    jar.saveFromResponse(museUrl, listOf(maxAgeZero, deletedVal))

    assertNull(jar.getCookieValue("hatch_sess", "muse.ai"))
    assertNull(jar.getCookieValue("hatch_native_auth_csrf", "muse.ai"))
    assertEquals(0, jar.loadForRequest(museUrl).size)
  }

  @Test
  fun `TempMailRepository marks summary-only messages for hydration and extracts OTP from full body`() {
    val repo = TempMailRepository(HttpInspectorStore())

    val summaryOnlyJson =
      """
      {
        "messages": [
          {
            "_id": "mob_summary_1",
            "from": "Muse <noreply@muse.ai>",
            "subject": "Verify your Muse email",
            "bodyPreview": "",
            "receivedAt": 1733351000
          }
        ]
      }
      """.trimIndent()
    val summaryMsgs = repo.parseMessagesFromJson(summaryOnlyJson, "test@temp-mail.org")
    assertEquals(1, summaryMsgs.size)
    assertFalse(summaryMsgs[0].isFullBodyLoaded)
    assertNull(summaryMsgs[0].extractedOtp)

    val hydratedJson =
      """
      {
        "messages": [
          {
            "_id": "mob_summary_1",
            "from": "Muse <noreply@muse.ai>",
            "subject": "Verify your Muse email",
            "bodyHtml": "<p>Enter code <b>749201</b> to confirm your account.</p>",
            "receivedAt": 1733351000
          }
        ]
      }
      """.trimIndent()
    val hydratedMsgs = repo.parseMessagesFromJson(hydratedJson, "test@temp-mail.org")
    assertEquals(1, hydratedMsgs.size)
    assertTrue(hydratedMsgs[0].isFullBodyLoaded)
    assertEquals("749201", hydratedMsgs[0].extractedOtp)
  }
}
