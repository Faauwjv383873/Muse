package com.example.network.autorefer

import kotlinx.serialization.Serializable

@Serializable
enum class AutoReferStatus {
  IDLE,
  RUNNING,
  PAUSED,
  COMPLETED,
  STOPPED,
  ERROR,
}

@Serializable
enum class AutoReferMailMode(val label: String) {
  AUTO("Auto (Random + Domain)"),
  RANDOM("Random (temp-mail.org)"),
  DOMAIN("Domain (temp-mail.io)"),
}

@Serializable
data class AutoReferLogEntry(
  val id: String = java.util.UUID.randomUUID().toString(),
  val timestampMs: Long = System.currentTimeMillis(),
  val iterationIndex: Int,
  val email: String,
  val code: String,
  val isSuccess: Boolean,
  val message: String,
  val redemptionStatus: String? = null,
  val step: String = "",
)

data class AutoReferUiState(
  val status: AutoReferStatus = AutoReferStatus.IDLE,
  val referralCode: String = "",
  val targetCount: Int = 5,
  val targetCountInput: String = "5",
  val mailMode: AutoReferMailMode = AutoReferMailMode.AUTO,
  val completedCount: Int = 0,
  val failedCount: Int = 0,
  val currentIteration: Int = 0,
  val currentStepText: String = "",
  val currentEmail: String? = null,
  val currentOtp: String? = null,
  val logs: List<AutoReferLogEntry> = emptyList(),
  val activeError: String? = null,
  val myInviteCode: String? = null,
) {
  val isRunning: Boolean
    get() = status == AutoReferStatus.RUNNING

  val progressFraction: Float
    get() = if (targetCount <= 0) 0f else (completedCount.toFloat() / targetCount.toFloat()).coerceIn(0f, 1f)

  val totalProcessed: Int
    get() = completedCount + failedCount
}
