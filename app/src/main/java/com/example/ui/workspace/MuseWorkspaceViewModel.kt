package com.example.ui.workspace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.network.MuseAuthRepository
import com.example.network.hatch.HatchBootstrapException
import com.example.network.workspace.ActivityEntryItem
import com.example.network.workspace.ApprovalItem
import com.example.network.workspace.ChatMessageItem
import com.example.network.workspace.ChatSessionSummary
import com.example.network.workspace.FeedUnitItem
import com.example.network.workspace.GoalItem
import com.example.network.workspace.IdeaCardItem
import com.example.network.workspace.MuseAccountOverview
import com.example.network.workspace.MuseNavTab
import com.example.network.workspace.MuseWorkspaceRepository
import com.example.network.workspace.RedeemCodeResult
import com.example.network.workspace.ScheduledTaskItem
import com.example.network.workspace.SpaceItem
import com.example.network.workspace.VmConnectionPhase
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MuseWorkspaceUiState(
  val vmPhase: VmConnectionPhase = VmConnectionPhase.DISCONNECTED,
  val vmStatusMessage: String = "Not connected",
  val activeTab: MuseNavTab = MuseNavTab.CHAT,
  val sessions: List<ChatSessionSummary> = emptyList(),
  val activeSessionId: String? = null,
  val activeSessionTitle: String = "Main chat",
  val messages: List<ChatMessageItem> = emptyList(),
  val lastHistorySeq: Long = 0L,
  val composerText: String = "",
  val isLoadingSessions: Boolean = false,
  val isLoadingHistory: Boolean = false,
  val isSendingMessage: Boolean = false,
  val streamingReplyText: String = "",
  val agentActivityText: String = "",
  val searchQuery: String = "",
  val searchResults: List<ChatSessionSummary>? = null,
  val isSearching: Boolean = false,
  val feedItems: List<FeedUnitItem> = emptyList(),
  val isLoadingFeed: Boolean = false,
  val ideaItems: List<IdeaCardItem> = emptyList(),
  val isLoadingIdeas: Boolean = false,
  val goalItems: List<GoalItem> = emptyList(),
  val isLoadingGoals: Boolean = false,
  val spaceItems: List<SpaceItem> = emptyList(),
  val isLoadingSpaces: Boolean = false,
  val taskItems: List<ScheduledTaskItem> = emptyList(),
  val activityItems: List<ActivityEntryItem> = emptyList(),
  val approvalItems: List<ApprovalItem> = emptyList(),
  val isLoadingTasks: Boolean = false,
  val overview: MuseAccountOverview = MuseAccountOverview(),
  val isLoadingOverview: Boolean = false,
  val isRedeemingCode: Boolean = false,
  val redeemResult: RedeemCodeResult? = null,
  val showRedeemDialog: Boolean = false,
  val workspaceError: String? = null,
  val snackMessage: String? = null,
)

class MuseWorkspaceViewModel(
  private val authRepository: MuseAuthRepository,
) : ViewModel() {

  private val repo = MuseWorkspaceRepository(authRepository)

  private val _uiState = MutableStateFlow(MuseWorkspaceUiState())
  val uiState: StateFlow<MuseWorkspaceUiState> = _uiState.asStateFlow()

  private var connectJob: Job? = null
  private var searchJob: Job? = null

  fun connectWorkspace(forceReconnect: Boolean = false) {
    if (connectJob?.isActive == true && !forceReconnect) return
    connectJob?.cancel()
    connectJob =
      viewModelScope.launch {
        if (forceReconnect) {
          repo.disconnect()
        }
        _uiState.update {
          it.copy(
            vmPhase = VmConnectionPhase.CONNECTING,
            vmStatusMessage = "Discovering VM & Noise XX handshake…",
            workspaceError = null,
          )
        }
        try {
          val vmId = repo.connectAndRegister()
          _uiState.update {
            it.copy(
              vmPhase = VmConnectionPhase.CONNECTED,
              vmStatusMessage = "VM $vmId online",
              overview = it.overview.copy(vmId = vmId),
            )
          }
          refreshInitialWorkspaceData()
        } catch (e: HatchBootstrapException) {
          _uiState.update {
            it.copy(
              vmPhase =
                when {
                  e.isGeoGatedOrWaitlist -> VmConnectionPhase.GEO_GATED
                  e.isVmStarting -> VmConnectionPhase.WAKING
                  else -> VmConnectionPhase.ERROR
                },
              vmStatusMessage = e.message ?: "VM bootstrap failed",
              workspaceError = e.message,
            )
          }
        } catch (e: Throwable) {
          _uiState.update {
            it.copy(
              vmPhase = VmConnectionPhase.ERROR,
              vmStatusMessage = e.message ?: "Connection failed",
              workspaceError = e.message ?: e.toString(),
            )
          }
        }
      }
  }

  private suspend fun refreshInitialWorkspaceData() = coroutineScope {
    val sessionsJob = async { loadSessionsInternal() }
    val historyJob = async { loadHistoryInternal(_uiState.value.activeSessionId) }
    val overviewJob = async { loadOverviewInternal() }
    val spacesJob = async { loadSpacesInternal() }
    sessionsJob.await()
    historyJob.await()
    overviewJob.await()
    spacesJob.await()
  }

  fun resetAndDisconnect() {
    connectJob?.cancel()
    searchJob?.cancel()
    repo.disconnect()
    _uiState.value = MuseWorkspaceUiState()
  }

  fun clearWorkspaceError() {
    _uiState.update { it.copy(workspaceError = null) }
  }

  fun clearSnackMessage() {
    _uiState.update { it.copy(snackMessage = null) }
  }

  fun selectTab(tab: MuseNavTab) {
    _uiState.update { it.copy(activeTab = tab, workspaceError = null) }
    when (tab) {
      MuseNavTab.CHAT -> {
        if (_uiState.value.vmPhase == VmConnectionPhase.DISCONNECTED) {
          connectWorkspace()
        } else {
          refreshSessions()
          refreshCurrentHistory()
        }
      }
      MuseNavTab.FEED -> if (_uiState.value.feedItems.isEmpty()) loadFeed()
      MuseNavTab.IDEAS -> if (_uiState.value.ideaItems.isEmpty()) loadIdeas()
      MuseNavTab.GOALS -> if (_uiState.value.goalItems.isEmpty()) loadGoals()
      MuseNavTab.SPACES -> if (_uiState.value.spaceItems.isEmpty()) loadSpaces()
      MuseNavTab.TASKS -> loadTasksAndActivity()
      MuseNavTab.SETTINGS -> loadOverview()
      MuseNavTab.SESSION_INSPECTOR -> Unit
    }
  }

  fun selectMainChat() {
    _uiState.update {
      it.copy(
        activeTab = MuseNavTab.CHAT,
        activeSessionId = null,
        activeSessionTitle = "Main chat",
        workspaceError = null,
      )
    }
    viewModelScope.launch { loadHistoryInternal(null) }
  }

  fun selectChatSession(session: ChatSessionSummary) {
    val targetId = if (!session.isThread) null else session.sessionId
    val targetTitle = if (!session.isThread) "Main chat" else session.title.ifBlank { "Side chat" }
    _uiState.update {
      it.copy(
        activeTab = MuseNavTab.CHAT,
        activeSessionId = targetId,
        activeSessionTitle = targetTitle,
        workspaceError = null,
      )
    }
    viewModelScope.launch {
      if (targetId != null) {
        repo.loadThreadRsc(targetId)
      }
      loadHistoryInternal(targetId)
    }
  }

  fun createNewChat(title: String?) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingHistory = true, workspaceError = null) }
      try {
        val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() }
        val newSid = repo.createSession(cleanTitle)
        loadSessionsInternal()
        _uiState.update {
          it.copy(
            activeTab = MuseNavTab.CHAT,
            activeSessionId = newSid,
            activeSessionTitle = cleanTitle ?: "New chat",
            messages = emptyList(),
            lastHistorySeq = 0L,
            isLoadingHistory = false,
            snackMessage = "Created new chat",
          )
        }
        loadHistoryInternal(newSid)
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(
            isLoadingHistory = false,
            workspaceError = "Could not create chat: ${e.message}",
          )
        }
      }
    }
  }

  fun renameChat(sessionId: String, newTitle: String) {
    val clean = newTitle.trim()
    if (clean.isEmpty()) return
    viewModelScope.launch {
      try {
        repo.renameSession(sessionId, clean)
        if (_uiState.value.activeSessionId == sessionId) {
          _uiState.update { it.copy(activeSessionTitle = clean) }
        }
        loadSessionsInternal()
        _uiState.update { it.copy(snackMessage = "Chat renamed") }
      } catch (e: Throwable) {
        _uiState.update { it.copy(workspaceError = "Rename failed: ${e.message}") }
      }
    }
  }

  fun togglePinChat(session: ChatSessionSummary) {
    viewModelScope.launch {
      try {
        repo.setSessionPinned(session.sessionId, !session.pinned)
        loadSessionsInternal()
      } catch (e: Throwable) {
        _uiState.update { it.copy(workspaceError = "Pin update failed: ${e.message}") }
      }
    }
  }

  fun deleteChat(sessionId: String) {
    viewModelScope.launch {
      try {
        repo.deleteSession(sessionId)
        if (_uiState.value.activeSessionId == sessionId) {
          selectMainChat()
        }
        loadSessionsInternal()
        _uiState.update { it.copy(snackMessage = "Chat deleted") }
      } catch (e: Throwable) {
        _uiState.update { it.copy(workspaceError = "Delete failed: ${e.message}") }
      }
    }
  }

  fun onComposerTextChanged(text: String) {
    _uiState.update { it.copy(composerText = text) }
  }

  fun sendMessage(overrideText: String? = null) {
    val text = (overrideText ?: _uiState.value.composerText).trim()
    if (text.isEmpty() || _uiState.value.isSendingMessage) return

    val activeSid = _uiState.value.activeSessionId
    val baselineSeq = _uiState.value.lastHistorySeq
    val optimisticUser =
      ChatMessageItem(
        id = "local_user_${System.currentTimeMillis()}",
        seq = baselineSeq + 1,
        isUser = true,
        text = text,
        timestampMs = System.currentTimeMillis(),
      )

    _uiState.update {
      it.copy(
        composerText = if (overrideText == null) "" else it.composerText,
        messages = it.messages + optimisticUser,
        isSendingMessage = true,
        streamingReplyText = "",
        agentActivityText = "Sending to Muse…",
        workspaceError = null,
      )
    }

    viewModelScope.launch {
      try {
        val replies =
          repo.sendMessageAndCollectReply(
            text = text,
            sessionId = activeSid,
            baselineSeq = baselineSeq,
            onDeltaText = { partial ->
              _uiState.update { it.copy(streamingReplyText = partial) }
            },
            onStatusText = { status ->
              _uiState.update { it.copy(agentActivityText = status) }
            },
          )
        loadHistoryInternal(activeSid)
        loadSessionsInternal()
        if (replies.isEmpty() && _uiState.value.streamingReplyText.isNotBlank()) {
          val fallbackMsg =
            ChatMessageItem(
              id = "stream_${System.currentTimeMillis()}",
              seq = _uiState.value.lastHistorySeq + 1,
              isUser = false,
              text = _uiState.value.streamingReplyText,
              timestampMs = System.currentTimeMillis(),
            )
          _uiState.update { it.copy(messages = it.messages + fallbackMsg) }
        }
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(
            workspaceError = "Message failed: ${e.message ?: e.toString()}",
          )
        }
      } finally {
        _uiState.update {
          it.copy(
            isSendingMessage = false,
            streamingReplyText = "",
            agentActivityText = "",
          )
        }
      }
    }
  }

  fun onSearchQueryChanged(query: String) {
    _uiState.update { it.copy(searchQuery = query) }
    searchJob?.cancel()
    val clean = query.trim()
    if (clean.isEmpty()) {
      _uiState.update { it.copy(searchResults = null, isSearching = false) }
      return
    }
    searchJob =
      viewModelScope.launch {
        delay(350L)
        _uiState.update { it.copy(isSearching = true) }
        try {
          val hits = repo.searchChats(clean)
          _uiState.update { it.copy(searchResults = hits, isSearching = false) }
        } catch (_: Throwable) {
          _uiState.update { it.copy(isSearching = false) }
        }
      }
  }

  fun refreshSessions() {
    viewModelScope.launch { loadSessionsInternal() }
  }

  fun refreshCurrentHistory() {
    viewModelScope.launch { loadHistoryInternal(_uiState.value.activeSessionId) }
  }

  private suspend fun loadSessionsInternal() {
    _uiState.update { it.copy(isLoadingSessions = true) }
    try {
      val list = repo.listSessions()
      _uiState.update { it.copy(sessions = list, isLoadingSessions = false) }
    } catch (e: Throwable) {
      _uiState.update {
        it.copy(
          isLoadingSessions = false,
          workspaceError = it.workspaceError ?: "Failed to load chats: ${e.message}",
        )
      }
    }
  }

  private suspend fun loadHistoryInternal(sessionId: String?) {
    _uiState.update { it.copy(isLoadingHistory = true) }
    try {
      val (maxSeq, msgs) = repo.fetchHistory(sessionId = sessionId, limit = 60)
      _uiState.update {
        it.copy(
          messages = msgs,
          lastHistorySeq = maxSeq,
          isLoadingHistory = false,
        )
      }
    } catch (e: Throwable) {
      _uiState.update {
        it.copy(
          isLoadingHistory = false,
          workspaceError = "Failed loading chat history: ${e.message}",
        )
      }
    }
  }

  fun loadFeed() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingFeed = true, workspaceError = null) }
      try {
        val items = repo.fetchFeed()
        _uiState.update { it.copy(feedItems = items, isLoadingFeed = false) }
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(isLoadingFeed = false, workspaceError = "Failed loading Feed: ${e.message}")
        }
      }
    }
  }

  fun reactToFeedUnit(unitId: String, reaction: String) {
    viewModelScope.launch {
      try {
        repo.reactToFeedUnit(unitId, reaction)
        _uiState.update { state ->
          state.copy(
            feedItems =
              state.feedItems.map { item ->
                if (item.unitId == unitId) item.copy(userReaction = reaction) else item
              }
          )
        }
      } catch (e: Throwable) {
        _uiState.update { it.copy(workspaceError = "Reaction failed: ${e.message}") }
      }
    }
  }

  fun regenerateFeed() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingFeed = true) }
      try {
        repo.regenerateFeed()
        val items = repo.fetchFeed()
        _uiState.update { it.copy(feedItems = items, isLoadingFeed = false, snackMessage = "Feed refreshed") }
      } catch (e: Throwable) {
        _uiState.update { it.copy(isLoadingFeed = false, workspaceError = "Feed refresh failed: ${e.message}") }
      }
    }
  }

  fun loadIdeas() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingIdeas = true, workspaceError = null) }
      try {
        val items = repo.fetchIdeas()
        _uiState.update { it.copy(ideaItems = items, isLoadingIdeas = false) }
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(isLoadingIdeas = false, workspaceError = "Failed loading Ideas: ${e.message}")
        }
      }
    }
  }

  fun runIdeaCard(idea: IdeaCardItem) {
    viewModelScope.launch {
      try {
        repo.executeIdea(idea.ideaId)
        _uiState.update {
          it.copy(
            activeTab = MuseNavTab.CHAT,
            activeSessionId = null,
            activeSessionTitle = "Main chat",
            snackMessage = "Running \"${idea.title}\" in Main chat",
          )
        }
        loadHistoryInternal(null)
      } catch (e: Throwable) {
        _uiState.update { it.copy(workspaceError = "Could not run idea: ${e.message}") }
      }
    }
  }

  fun loadGoals() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingGoals = true, workspaceError = null) }
      try {
        val items = repo.fetchGoals()
        _uiState.update { it.copy(goalItems = items, isLoadingGoals = false) }
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(isLoadingGoals = false, workspaceError = "Failed loading Goals: ${e.message}")
        }
      }
    }
  }

  fun deleteGoal(goalId: String) {
    viewModelScope.launch {
      try {
        repo.deleteGoal(goalId)
        _uiState.update { state ->
          state.copy(goalItems = state.goalItems.filterNot { it.goalId == goalId })
        }
      } catch (e: Throwable) {
        _uiState.update { it.copy(workspaceError = "Could not delete goal: ${e.message}") }
      }
    }
  }

  fun loadSpaces() {
    viewModelScope.launch { loadSpacesInternal() }
  }

  private suspend fun loadSpacesInternal() {
    _uiState.update { it.copy(isLoadingSpaces = true) }
    try {
      val items = repo.fetchSpaces()
      _uiState.update { it.copy(spaceItems = items, isLoadingSpaces = false) }
    } catch (e: Throwable) {
      _uiState.update {
        it.copy(isLoadingSpaces = false, workspaceError = it.workspaceError ?: "Failed loading Spaces: ${e.message}")
      }
    }
  }

  fun loadTasksAndActivity() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingTasks = true, workspaceError = null) }
      try {
        val (tasks, acts, approvals) = repo.fetchTasksActivityAndApprovals()
        _uiState.update {
          it.copy(
            taskItems = tasks,
            activityItems = acts,
            approvalItems = approvals,
            isLoadingTasks = false,
          )
        }
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(isLoadingTasks = false, workspaceError = "Failed loading Tasks: ${e.message}")
        }
      }
    }
  }

  fun toggleTaskEnabled(task: ScheduledTaskItem) {
    viewModelScope.launch {
      try {
        repo.toggleTaskEnabled(task.jobId, task.enabled)
        _uiState.update { state ->
          state.copy(
            taskItems =
              state.taskItems.map { t ->
                if (t.jobId == task.jobId) t.copy(enabled = !t.enabled) else t
              }
          )
        }
      } catch (e: Throwable) {
        _uiState.update { it.copy(workspaceError = "Task toggle failed: ${e.message}") }
      }
    }
  }

  fun runTaskNow(task: ScheduledTaskItem) {
    viewModelScope.launch {
      try {
        repo.runTaskNow(task.jobId)
        _uiState.update { it.copy(snackMessage = "Triggered ${task.title}") }
        loadTasksAndActivity()
      } catch (e: Throwable) {
        _uiState.update { it.copy(workspaceError = "Could not run task: ${e.message}") }
      }
    }
  }

  fun loadOverview() {
    viewModelScope.launch { loadOverviewInternal() }
  }

  private suspend fun loadOverviewInternal() {
    _uiState.update { it.copy(isLoadingOverview = true) }
    try {
      val overview = repo.fetchAccountOverview()
      _uiState.update { it.copy(overview = overview, isLoadingOverview = false) }
    } catch (_: Throwable) {
      _uiState.update { it.copy(isLoadingOverview = false) }
    }
  }

  fun openRedeemDialog() {
    _uiState.update { it.copy(showRedeemDialog = true, redeemResult = null) }
  }

  fun closeRedeemDialog() {
    _uiState.update { it.copy(showRedeemDialog = false) }
  }

  fun redeemReferralCode(code: String) {
    val clean = code.trim().uppercase()
    if (clean.isBlank()) return
    viewModelScope.launch {
      _uiState.update { it.copy(isRedeemingCode = true) }
      try {
        val result = repo.redeemInviteCode(clean)
        _uiState.update {
          it.copy(
            isRedeemingCode = false,
            redeemResult = result,
            snackMessage = if (result.success) "1 Billion Muse tokens successfully added!" else result.errorMessage,
          )
        }
        loadOverviewInternal()
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(
            isRedeemingCode = false,
            redeemResult = RedeemCodeResult(success = false, errorMessage = e.message ?: e.toString()),
            workspaceError = "Redeem failed: ${e.message}",
          )
        }
      }
    }
  }

  class Factory(
    private val authRepository: MuseAuthRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return MuseWorkspaceViewModel(authRepository) as T
    }
  }
}
