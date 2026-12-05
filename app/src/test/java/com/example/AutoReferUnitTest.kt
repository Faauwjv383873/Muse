package com.example

import com.example.network.autorefer.AutoReferLogEntry
import com.example.network.autorefer.AutoReferStatus
import com.example.network.autorefer.AutoReferUiState
import com.example.network.autorefer.ReferralAttemptResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoReferUnitTest {

  @Test
  fun `AutoReferUiState computes progressFraction correctly`() {
    val initial = AutoReferUiState(targetCount = 5, completedCount = 0)
    assertEquals(0f, initial.progressFraction, 0.001f)
    assertFalse(initial.isRunning)

    val halfDone = AutoReferUiState(targetCount = 4, completedCount = 2, status = AutoReferStatus.RUNNING)
    assertEquals(0.5f, halfDone.progressFraction, 0.001f)
    assertTrue(halfDone.isRunning)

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
}
