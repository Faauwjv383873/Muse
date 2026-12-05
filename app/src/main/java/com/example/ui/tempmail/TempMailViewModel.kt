package com.example.ui.tempmail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.network.HttpInspectorStore
import com.example.network.tempmail.TempMailAccount
import com.example.network.tempmail.TempMailCryptoAndOtp
import com.example.network.tempmail.TempMailDomain
import com.example.network.tempmail.TempMailMessage
import com.example.network.tempmail.TempMailProviderType
import com.example.network.tempmail.TempMailRepository
import com.example.network.tempmail.TempMailStorage
import com.example.network.tempmail.TempMailStoreSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TempMailUiState(
  val accounts: List<TempMailAccount> = emptyList(),
  val activeEmail: String? = null,
  val domains: List<TempMailDomain> = emptyList(),
  val isLoadingDomains: Boolean = false,
  val isCreatingEmail: Boolean = false,
  val isPollingNow: Boolean = false,
  val isAutoPollingEnabled: Boolean = true,
  val isScreenVisible: Boolean = false,
  val selectedMessageId: String? = null,
  val isLoadingFullBody: Boolean = false,
  val showCreateModal: Boolean = false,
  val showSwitchModal: Boolean = false,
  val switchFilter: TempMailProviderType? = null,
  val errorMessage: String? = null,
  val lastUpdatedMs: Long = 0L,
  val snackMessage: String? = null,
) {
  val activeAccount: TempMailAccount?
    get() = accounts.firstOrNull { it.email.equals(activeEmail, ignoreCase = true) }

  val activeMessages: List<TempMailMessage>
    get() = activeAccount?.messages.orEmpty()

  val unreadCount: Int
    get() = activeMessages.count { !it.isRead }

  val latestOtp: String?
    get() = activeMessages.firstOrNull { !it.extractedOtp.isNullOrBlank() }?.extractedOtp

  val selectedMessage: TempMailMessage?
    get() = activeMessages.firstOrNull { it.id == selectedMessageId }
}

class TempMailViewModel(
  application: Application,
  inspectorStore: HttpInspectorStore,
) : AndroidViewModel(application) {

  private val storage = TempMailStorage(application)
  private val repo = TempMailRepository(inspectorStore)

  private val _uiState = MutableStateFlow(TempMailUiState())
  val uiState: StateFlow<TempMailUiState> = _uiState.asStateFlow()

  private var pollingJob: Job? = null

  init {
    val snapshot = storage.loadSnapshot()
    _uiState.update {
      it.copy(
        accounts = snapshot.accounts,
        activeEmail = snapshot.activeEmail ?: snapshot.accounts.firstOrNull()?.email,
      )
    }
  }

  fun setScreenActive(visible: Boolean) {
    val prevVisible = _uiState.value.isScreenVisible
    if (prevVisible == visible) return
    _uiState.update { it.copy(isScreenVisible = visible) }
    if (visible) {
      if (_uiState.value.domains.isEmpty()) {
        loadDomains()
      }
      restartPollingLoopIfNeeded()
    } else {
      pollingJob?.cancel()
      pollingJob = null
    }
  }

  fun setAutoPollingEnabled(enabled: Boolean) {
    _uiState.update { it.copy(isAutoPollingEnabled = enabled) }
    restartPollingLoopIfNeeded()
  }

  fun openCreateModal() {
    _uiState.update { it.copy(showCreateModal = true, errorMessage = null) }
    if (_uiState.value.domains.isEmpty()) {
      loadDomains()
    }
  }

  fun closeCreateModal() {
    _uiState.update { it.copy(showCreateModal = false) }
  }

  fun openSwitchModal() {
    _uiState.update { it.copy(showSwitchModal = true) }
  }

  fun closeSwitchModal() {
    _uiState.update { it.copy(showSwitchModal = false) }
  }

  fun setSwitchFilter(filter: TempMailProviderType?) {
    _uiState.update { it.copy(switchFilter = filter) }
  }

  fun clearError() {
    _uiState.update { it.copy(errorMessage = null) }
  }

  fun clearSnackMessage() {
    _uiState.update { it.copy(snackMessage = null) }
  }

  fun loadDomains() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingDomains = true) }
      try {
        val fetched = repo.fetchAvailableDomains()
        _uiState.update { it.copy(domains = fetched, isLoadingDomains = false) }
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(
            isLoadingDomains = false,
            errorMessage = "Could not load custom domains: ${e.message ?: e.toString()}",
          )
        }
      }
    }
  }

  fun createRandomEmail() {
    viewModelScope.launch {
      _uiState.update { it.copy(isCreatingEmail = true, errorMessage = null) }
      try {
        val created = repo.createRandomMailbox()
        saveAndActivateAccount(created, closeModal = true, toast = "Created ${created.email}")
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(
            isCreatingEmail = false,
            errorMessage = e.message ?: e.toString(),
          )
        }
      }
    }
  }

  fun createDomainEmail(username: String, domain: String) {
    viewModelScope.launch {
      _uiState.update { it.copy(isCreatingEmail = true, errorMessage = null) }
      try {
        val created = repo.createCustomDomainMailbox(username, domain)
        saveAndActivateAccount(created, closeModal = true, toast = "Activated ${created.email}")
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(
            isCreatingEmail = false,
            errorMessage = e.message ?: e.toString(),
          )
        }
      }
    }
  }

  fun createPopularGmailEmail(addressOrBase: String, generateDotTrick: Boolean) {
    val trimmed = addressOrBase.trim().lowercase()
    if (trimmed.isBlank()) {
      _uiState.update { it.copy(errorMessage = "Enter a Gmail address or base username.") }
      return
    }
    val existing = _uiState.value.accounts.map { it.email }.toSet()
    val finalEmail =
      if (generateDotTrick) {
        TempMailCryptoAndOtp.generateGmailDotVariant(trimmed, existing)
      } else {
        if (trimmed.contains("@")) trimmed else "$trimmed@gmail.com"
      }

    val account =
      TempMailAccount(
        email = finalEmail,
        provider = TempMailProviderType.POPULAR,
        createdAtMs = System.currentTimeMillis(),
      )
    saveAndActivateAccount(account, closeModal = true, toast = "Activated $finalEmail")
  }

  fun switchAccount(email: String) {
    _uiState.update {
      it.copy(
        activeEmail = email,
        selectedMessageId = null,
        showSwitchModal = false,
        errorMessage = null,
      )
    }
    persistCurrentState()
    restartPollingLoopIfNeeded()
  }

  fun deleteAccount(email: String) {
    _uiState.update { state ->
      val updated = state.accounts.filterNot { it.email.equals(email, ignoreCase = true) }
      val nextActive =
        if (state.activeEmail.equals(email, ignoreCase = true)) {
          updated.firstOrNull()?.email
        } else {
          state.activeEmail
        }
      state.copy(
        accounts = updated,
        activeEmail = nextActive,
        selectedMessageId = if (state.activeEmail.equals(email, ignoreCase = true)) null else state.selectedMessageId,
      )
    }
    persistCurrentState()
    restartPollingLoopIfNeeded()
  }

  fun refreshActiveInbox() {
    val active = _uiState.value.activeAccount ?: return
    viewModelScope.launch {
      pollSingleAccount(active)
    }
  }

  fun openMessage(message: TempMailMessage) {
    val active = _uiState.value.activeAccount ?: return
    markMessageRead(active.email, message.id)
    _uiState.update {
      it.copy(
        selectedMessageId = message.id,
        isLoadingFullBody = active.provider == TempMailProviderType.RANDOM && !message.isFullBodyLoaded,
      )
    }

    if (active.provider == TempMailProviderType.RANDOM && !message.isFullBodyLoaded) {
      viewModelScope.launch {
        try {
          val full = repo.fetchRandomFullMessage(active, message.id)
          if (full != null) {
            mergeUpdatedMessage(active.email, full.copy(isRead = true))
          }
        } catch (_: Throwable) {
          // Preview already visible cleanly
        } finally {
          _uiState.update { it.copy(isLoadingFullBody = false) }
        }
      }
    }
  }

  fun closeMessageDetail() {
    _uiState.update { it.copy(selectedMessageId = null, isLoadingFullBody = false) }
  }

  private fun saveAndActivateAccount(
    account: TempMailAccount,
    closeModal: Boolean,
    toast: String,
  ) {
    _uiState.update { state ->
      val withoutDup = state.accounts.filterNot { it.email.equals(account.email, ignoreCase = true) }
      state.copy(
        accounts = listOf(account) + withoutDup,
        activeEmail = account.email,
        selectedMessageId = null,
        isCreatingEmail = false,
        showCreateModal = if (closeModal) false else state.showCreateModal,
        snackMessage = toast,
      )
    }
    persistCurrentState()
    restartPollingLoopIfNeeded()
  }

  private fun restartPollingLoopIfNeeded() {
    pollingJob?.cancel()
    val state = _uiState.value
    if (!state.isScreenVisible || !state.isAutoPollingEnabled || state.activeAccount == null) {
      return
    }
    pollingJob =
      viewModelScope.launch {
        while (isActive) {
          val currentActive = _uiState.value.activeAccount ?: break
          pollSingleAccount(currentActive)
          delay(POLL_INTERVAL_MS)
        }
      }
  }

  private suspend fun pollSingleAccount(account: TempMailAccount) {
    _uiState.update { it.copy(isPollingNow = true) }
    try {
      val outcome = repo.pollMessages(account)
      if (!outcome.notModified) {
        val currentAcc = _uiState.value.accounts.firstOrNull { it.email.equals(account.email, ignoreCase = true) }
        val existingById = currentAcc?.messages?.associateBy { it.id }.orEmpty()

        // Preserve previously loaded full HTML body and read state across polls
        val merged =
          outcome.messages.map { incoming ->
            val prev = existingById[incoming.id]
            if (prev != null && prev.isFullBodyLoaded && !incoming.isFullBodyLoaded) {
              prev
            } else {
              incoming.copy(isRead = prev?.isRead == true)
            }
          }

        // For Mode A (mob2.temp-mail.org), auto-fetch full body for newly arrived messages so OTP extractor sees full HTML
        val hydrated =
          if (account.provider == TempMailProviderType.RANDOM) {
            merged.map { msg ->
              if (!msg.isFullBodyLoaded && existingById[msg.id] == null) {
                runCatching { repo.fetchRandomFullMessage(account, msg.id) }.getOrNull() ?: msg
              } else {
                msg
              }
            }
          } else {
            merged
          }

        _uiState.update { state ->
          val updatedAccounts =
            state.accounts.map { acc ->
              if (acc.email.equals(account.email, ignoreCase = true)) {
                acc.copy(
                  etag = outcome.newEtag ?: acc.etag,
                  messages = hydrated,
                )
              } else {
                acc
              }
            }
          state.copy(
            accounts = updatedAccounts,
            isPollingNow = false,
            lastUpdatedMs = System.currentTimeMillis(),
            errorMessage = null,
          )
        }
        persistCurrentState()
      } else {
        _uiState.update {
          it.copy(
            isPollingNow = false,
            lastUpdatedMs = System.currentTimeMillis(),
            errorMessage = null,
          )
        }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      _uiState.update {
        it.copy(
          isPollingNow = false,
          errorMessage = e.message ?: e.toString(),
        )
      }
    }
  }

  private fun markMessageRead(email: String, messageId: String) {
    _uiState.update { state ->
      state.copy(
        accounts =
          state.accounts.map { acc ->
            if (!acc.email.equals(email, ignoreCase = true)) acc
            else {
              acc.copy(
                messages =
                  acc.messages.map { m ->
                    if (m.id == messageId) m.copy(isRead = true) else m
                  }
              )
            }
          }
      )
    }
    persistCurrentState()
  }

  private fun mergeUpdatedMessage(email: String, updated: TempMailMessage) {
    _uiState.update { state ->
      state.copy(
        accounts =
          state.accounts.map { acc ->
            if (!acc.email.equals(email, ignoreCase = true)) acc
            else {
              acc.copy(
                messages =
                  acc.messages.map { m ->
                    if (m.id == updated.id) updated else m
                  }
              )
            }
          }
      )
    }
    persistCurrentState()
  }

  private fun persistCurrentState() {
    val s = _uiState.value
    storage.saveSnapshot(
      TempMailStoreSnapshot(
        activeEmail = s.activeEmail,
        accounts = s.accounts,
      )
    )
  }

  override fun onCleared() {
    super.onCleared()
    pollingJob?.cancel()
  }

  class Factory(
    private val application: Application,
    private val inspectorStore: HttpInspectorStore,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return TempMailViewModel(application, inspectorStore) as T
    }
  }

  companion object {
    private const val POLL_INTERVAL_MS = 5_000L
  }
}
