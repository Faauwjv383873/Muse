package com.example.ui.autorefer

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.network.HttpInspectorStore
import com.example.network.autorefer.AutoReferEngine
import com.example.network.autorefer.AutoReferLogEntry
import com.example.network.autorefer.AutoReferMailMode
import com.example.network.autorefer.AutoReferStatus
import com.example.network.autorefer.AutoReferUiState
import com.example.network.autorefer.ReferralAttemptResult
import com.example.network.tempmail.TempMailRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AutoReferViewModel(
  application: Application,
  inspectorStore: HttpInspectorStore,
) : AndroidViewModel(application) {

  private val tempMailRepo = TempMailRepository(inspectorStore)
  private val engine = AutoReferEngine(tempMailRepo, inspectorStore)

  private val _uiState = MutableStateFlow(AutoReferUiState())
  val uiState: StateFlow<AutoReferUiState> = _uiState.asStateFlow()

  private var runnerJob: Job? = null

  fun onReferralCodeChanged(code: String) {
    _uiState.update { it.copy(referralCode = code.trim(), activeError = null) }
  }

  fun onTargetCountChanged(input: String) {
    val clean = input.filter { it.isDigit() }
    val parsed = clean.toIntOrNull()?.coerceIn(1, 100) ?: 1
    _uiState.update { it.copy(targetCountInput = clean, targetCount = parsed) }
  }

  fun onSelectPresetCount(count: Int) {
    _uiState.update {
      it.copy(
        targetCount = count.coerceIn(1, 100),
        targetCountInput = count.toString(),
      )
    }
  }

  fun onSelectMailMode(mode: AutoReferMailMode) {
    _uiState.update { it.copy(mailMode = mode) }
  }

  fun setMyInviteCode(code: String?) {
    if (code.isNullOrBlank()) return
    _uiState.update { cur ->
      val newMyCode = code.trim().uppercase()
      cur.copy(
        myInviteCode = newMyCode,
        referralCode = if (cur.referralCode.isBlank()) newMyCode else cur.referralCode,
      )
    }
  }

  fun useMyInviteCode() {
    val myCode = _uiState.value.myInviteCode ?: return
    _uiState.update { it.copy(referralCode = myCode, activeError = null) }
  }

  fun startAutoRefer() {
    val code = _uiState.value.referralCode.trim().uppercase()
    if (code.isBlank()) {
      _uiState.update { it.copy(activeError = "Please enter a referral code or select your own code.") }
      return
    }

    val target = _uiState.value.targetCount.coerceAtLeast(1)
    val selectedMailMode = _uiState.value.mailMode

    runnerJob?.cancel()
    runnerJob = viewModelScope.launch {
      _uiState.update {
        it.copy(
          status = AutoReferStatus.RUNNING,
          referralCode = code,
          targetCount = target,
          completedCount = 0,
          failedCount = 0,
          currentIteration = 0,
          currentStepText = "Starting automated referral runner…",
          currentEmail = null,
          currentOtp = null,
          activeError = null,
        )
      }

      for (i in 1..target) {
        if (!coroutineContext.isActive) break

        _uiState.update {
          it.copy(
            currentIteration = i,
            currentStepText = "Preparing referral $i of $target…",
            currentOtp = null,
          )
        }

        val result =
          try {
            engine.executeSingleReferral(
              referralCode = code,
              iterationIndex = i,
              mailMode = selectedMailMode,
              onStepUpdate = { stepText, email, otp ->
                _uiState.update {
                  it.copy(
                    currentStepText = stepText,
                    currentEmail = email ?: it.currentEmail,
                    currentOtp = otp ?: it.currentOtp,
                  )
                }
              },
            )
          } catch (e: CancellationException) {
            _uiState.update {
              it.copy(
                status = AutoReferStatus.STOPPED,
                currentStepText = "Auto Refer stopped by user.",
              )
            }
            return@launch
          }

        when (result) {
          is ReferralAttemptResult.Success -> {
            val log =
              AutoReferLogEntry(
                iterationIndex = i,
                email = result.email,
                code = result.code,
                isSuccess = true,
                message = result.message,
                redemptionStatus = result.redemptionStatus,
                step = "Completed",
              )
            _uiState.update {
              it.copy(
                completedCount = it.completedCount + 1,
                logs = listOf(log) + it.logs,
                currentStepText = "Referral $i succeeded! (${it.completedCount + 1}/$target)",
              )
            }
          }
          is ReferralAttemptResult.Failure -> {
            val log =
              AutoReferLogEntry(
                iterationIndex = i,
                email = result.email,
                code = result.code,
                isSuccess = false,
                message = "${result.step} failed: ${result.errorMessage}",
                step = result.step,
              )
            _uiState.update {
              it.copy(
                failedCount = it.failedCount + 1,
                logs = listOf(log) + it.logs,
                currentStepText = "Referral $i failed at ${result.step}.",
              )
            }
          }
        }

        // Small pause between referrals to avoid sudden rate-limiting
        if (i < target && coroutineContext.isActive) {
          _uiState.update { it.copy(currentStepText = "Cooldown before next referral (2s)…") }
          delay(2000L)
        }
      }

      val finalSuccess = _uiState.value.completedCount
      val finalFailed = _uiState.value.failedCount
      _uiState.update {
        it.copy(
          status = AutoReferStatus.COMPLETED,
          currentStepText = "Finished! $finalSuccess successful, $finalFailed failed.",
        )
      }
    }
  }

  fun stopAutoRefer() {
    runnerJob?.cancel()
    runnerJob = null
    _uiState.update {
      it.copy(
        status = AutoReferStatus.STOPPED,
        currentStepText = "Auto Refer stopped.",
      )
    }
  }

  fun clearLogs() {
    _uiState.update {
      it.copy(
        logs = emptyList(),
        completedCount = 0,
        failedCount = 0,
        currentIteration = 0,
        currentStepText = "",
        currentEmail = null,
      )
    }
  }

  fun dismissError() {
    _uiState.update { it.copy(activeError = null) }
  }

  class Factory(
    private val application: Application,
    private val inspectorStore: HttpInspectorStore,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return AutoReferViewModel(application, inspectorStore) as T
    }
  }
}
