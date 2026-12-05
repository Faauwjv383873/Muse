package com.example.ui.workspace

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.example.network.MuseAuthRepository
import com.example.network.StoredCookie
import com.example.network.hatch.HatchBootstrapException
import com.example.network.workspace.ActivityEntryItem
import com.example.network.workspace.ApprovalItem
import com.example.network.workspace.ChatMessageItem
import com.example.network.workspace.ChatSessionSummary
import com.example.network.workspace.FeedUnitItem
import com.example.network.workspace.GoalItem
import com.example.network.workspace.IdeaCardItem
import com.example.network.workspace.MuseAccountOverview
import com.example.network.workspace.MuseJsonParsers
import com.example.network.workspace.MuseNavTab
import com.example.network.workspace.MuseWorkspaceRepository
import com.example.network.workspace.MuseWorkspaceSnapshot
import com.example.network.workspace.RedeemCodeResult
import com.example.network.workspace.ScheduledTaskItem
import com.example.network.workspace.SoulMemoryOverview
import com.example.network.workspace.SpaceItem
import com.example.network.workspace.VmConnectionPhase
import com.example.network.workspace.VoiceCallPhase
import com.example.network.workspace.VoiceCallUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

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
  val soulMemory: SoulMemoryOverview = SoulMemoryOverview(),
  val isLoadingTasks: Boolean = false,
  val overview: MuseAccountOverview = MuseAccountOverview(),
  val isLoadingOverview: Boolean = false,
  val isRevealingInviteCode: Boolean = false,
  val stripePublishableKey: String? = null,
  val isRedeemingCode: Boolean = false,
  val redeemResult: RedeemCodeResult? = null,
  val showRedeemDialog: Boolean = false,
  val appearanceMode: Int = 2, // 0: Light, 1: Dark, 2: System
  val voiceCall: VoiceCallUiState = VoiceCallUiState(),
  val workspaceError: String? = null,
  val snackMessage: String? = null,
)

class MuseWorkspaceViewModel(
  private val authRepository: MuseAuthRepository,
) : ViewModel() {

  private val repo = MuseWorkspaceRepository(authRepository)

  private val _uiState = MutableStateFlow(MuseWorkspaceUiState())
  val uiState: StateFlow<MuseWorkspaceUiState> = _uiState.asStateFlow()

  private val _sessionExpiredEvents = MutableSharedFlow<String>(extraBufferCapacity = 2)
  val sessionExpiredEvents: SharedFlow<String> = _sessionExpiredEvents.asSharedFlow()

  private var connectJob: Job? = null
  private var searchJob: Job? = null
  private var eventObserverJob: Job? = null
  private var voiceKeepAliveJob: Job? = null
  private var voiceTranscriptPollJob: Job? = null
  private var voiceWatchdogJob: Job? = null

  init {
    val savedAppearance = authRepository.getAppearanceMode()
    _uiState.update { it.copy(appearanceMode = savedAppearance) }

    viewModelScope.launch {
      val cachedSnap =
        if (authRepository.hasActiveSessionCookie()) {
          withContext(Dispatchers.IO) { authRepository.getPersistedWorkspaceSnapshot() }
        } else {
          null
        }
      if (cachedSnap != null) {
        _uiState.update {
          it.copy(
            sessions = cachedSnap.sessions,
            activeSessionId = cachedSnap.activeSessionId,
            activeSessionTitle = cachedSnap.activeSessionTitle.ifBlank { "Main chat" },
            messages = cachedSnap.messages,
            lastHistorySeq = cachedSnap.lastHistorySeq,
            overview = cachedSnap.overview,
            vmStatusMessage =
              cachedSnap.overview.vmId.takeIf { id -> id.isNotBlank() }?.let { id -> "Reconnecting VM $id…" }
                ?: "Reconnecting Muse VM…",
          )
        }
      }
    }

    viewModelScope.launch {
      repo.gateway.isConnectedFlow.collect { connected ->
        _uiState.update { state ->
          when {
            connected && state.vmPhase != VmConnectionPhase.CONNECTED ->
              state.copy(
                vmPhase = VmConnectionPhase.CONNECTED,
                vmStatusMessage =
                  state.overview.vmId.takeIf { it.isNotBlank() }?.let { "VM $it online" } ?: "VM online",
                workspaceError = null,
              )
            !connected && state.vmPhase == VmConnectionPhase.CONNECTED ->
              state.copy(
                vmPhase = VmConnectionPhase.DISCONNECTED,
                vmStatusMessage = "VM disconnected — tap Reconnect or send a message",
              )
            else -> state
          }
        }
      }
    }
  }

  private fun persistWorkspaceSnapshot() {
    if (!authRepository.hasActiveSessionCookie()) return
    val st = _uiState.value
    if (st.messages.isEmpty() && st.sessions.isEmpty() && st.overview.vmId.isBlank()) return
    val snap =
      MuseWorkspaceSnapshot(
        activeSessionId = st.activeSessionId,
        activeSessionTitle = st.activeSessionTitle,
        sessions = st.sessions.take(30),
        messages = if (st.activeSessionId == null) st.messages.takeLast(60) else emptyList(),
        lastHistorySeq = if (st.activeSessionId == null) st.lastHistorySeq else 0L,
        overview = st.overview,
        savedAtMs = System.currentTimeMillis(),
      )
    authRepository.savePersistedWorkspaceSnapshot(snap)
  }

  fun getCookiesSnapshot(): List<StoredCookie> = repo.getCookiesSnapshot()

  @Volatile
  private var cachedImageLoader: ImageLoader? = null

  fun getImageLoader(context: Context): ImageLoader {
    cachedImageLoader?.let { return it }
    return synchronized(this) {
      cachedImageLoader ?: repo.createAuthenticatedImageLoader(context).also {
        cachedImageLoader = it
      }
    }
  }

  private fun handleSessionExpiredIfApplicable(error: Throwable): Boolean {
    val isExpired =
      (error is HatchBootstrapException && error.isSessionExpired) ||
        !authRepository.hasActiveSessionCookie()
    if (!isExpired) return false
    val msg = error.message?.takeIf { it.isNotBlank() }
      ?: "Muse session expired or invalidated (HTTP 401). Please sign in again."
    repo.disconnect(clearBootstrapCache = true)
    _uiState.update {
      it.copy(
        vmPhase = VmConnectionPhase.SESSION_EXPIRED,
        vmStatusMessage = "Session expired — please sign in again",
        workspaceError = msg,
        isLoadingSessions = false,
        isLoadingHistory = false,
        isLoadingFeed = false,
        isLoadingIdeas = false,
        isLoadingGoals = false,
        isLoadingSpaces = false,
        isLoadingTasks = false,
        isSendingMessage = false,
      )
    }
    _sessionExpiredEvents.tryEmit(msg)
    return true
  }

  fun connectWorkspace(forceReconnect: Boolean = false) {
    if (!authRepository.hasActiveSessionCookie()) {
      handleSessionExpiredIfApplicable(
        HatchBootstrapException("Muse session expired or missing (hatch_sess). Please sign in again.", isSessionExpired = true)
      )
      return
    }
    if (connectJob?.isActive == true && !forceReconnect) return
    connectJob?.cancel()
    connectJob =
      viewModelScope.launch {
        if (forceReconnect) {
          repo.disconnect(clearBootstrapCache = true)
        }
        _uiState.update {
          it.copy(
            vmPhase = VmConnectionPhase.CONNECTING,
            vmStatusMessage = "Connecting to Muse VM…",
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
              workspaceError = null,
            )
          }
          startIncomingChatObserver()
          refreshInitialWorkspaceData()
        } catch (e: HatchBootstrapException) {
          if (handleSessionExpiredIfApplicable(e)) return@launch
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
          if (handleSessionExpiredIfApplicable(e)) return@launch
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
    // Load active chat history & session list first so Chat becomes interactive immediately
    val historyJob = async { loadHistoryInternal(_uiState.value.activeSessionId) }
    val sessionsJob = async { loadSessionsInternal() }
    historyJob.await()
    sessionsJob.await()
    // Warm account overview & spaces quietly in the background without blocking chat
    viewModelScope.launch { loadOverviewInternal() }
    viewModelScope.launch { loadSpacesInternal(showError = false) }
  }

  private fun startIncomingChatObserver() {
    if (eventObserverJob?.isActive == true) return
    eventObserverJob =
      viewModelScope.launch {
        repo.gateway.chatEvents.collect { ev ->
          if (_uiState.value.isSendingMessage) return@collect
          val evName = ev["event"]?.jsonPrimitive?.contentOrNull
            ?: ev["event_name"]?.jsonPrimitive?.contentOrNull
            ?: ""
          val isCallActive = _uiState.value.voiceCall.phase == VoiceCallPhase.ACTIVE
          val isWantedEvent =
            evName == "message.assistant" ||
              evName == "delta.presentation" ||
              (isCallActive && evName == "message.user")
          if (!isWantedEvent) return@collect

          val payload = ev["payload"] as? JsonObject
          val evSid = ev["session_id"]?.jsonPrimitive?.contentOrNull
            ?: payload?.get("session_id")?.jsonPrimitive?.contentOrNull
          val activeSid = _uiState.value.activeSessionId
          val sessionMatches =
            if (activeSid.isNullOrBlank()) {
              evSid.isNullOrBlank() || evSid == "main"
            } else {
              evSid == null || evSid == activeSid
            }
          if (!sessionMatches) return@collect

          val parsed = MuseJsonParsers.parseSingleChatEvent(ev) ?: return@collect
          if (parsed.isUser && !isCallActive) return@collect

          _uiState.update { state ->
            val exists = state.messages.any { m ->
              m.id == parsed.id || (parsed.imageUrl != null && m.imageUrl == parsed.imageUrl)
            }
            if (exists) state
            else {
              state.copy(
                messages = state.messages + parsed,
                lastHistorySeq = maxOf(state.lastHistorySeq, parsed.seq),
              )
            }
          }
        }
      }
  }

  fun startLiveVoiceCall() {
    val currentPhase = _uiState.value.voiceCall.phase
    if (currentPhase == VoiceCallPhase.PREPARING || currentPhase == VoiceCallPhase.ACTIVE) return

    voiceKeepAliveJob?.cancel()
    voiceTranscriptPollJob?.cancel()
    voiceWatchdogJob?.cancel()

    _uiState.update {
      it.copy(
        voiceCall =
          VoiceCallUiState(
            phase = VoiceCallPhase.PREPARING,
            isMicMuted = false,
            isSpeakerOn = true,
            webSessionReady = false,
            showWebCallSheet = false,
            statusText = "Waking Muse VM…",
            errorMessage = null,
          ),
      )
    }

    viewModelScope.launch {
      try {
        val prep = repo.prepareVoiceCall(_uiState.value.activeSessionId)
        _uiState.update {
          it.copy(
            vmPhase = VmConnectionPhase.CONNECTED,
            overview = it.overview.copy(vmId = prep.vmId),
            voiceCall =
              it.voiceCall.copy(
                phase = VoiceCallPhase.ACTIVE,
                avatarPresentationEnabled = prep.avatarPresentationEnabled,
                avatarIdleVideoUrl = prep.avatarIdleVideoUrl,
                targetUrl = prep.targetUrl,
                statusText = "Connecting live voice…",
                errorMessage = null,
              ),
          )
        }
        startVoiceCallLoops(prep.vmId)
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(
            voiceCall =
              it.voiceCall.copy(
                phase = VoiceCallPhase.ERROR,
                statusText = "Call setup failed",
                errorMessage = e.message ?: e.toString(),
              ),
          )
        }
      }
    }
  }

  private fun startVoiceCallLoops(vmId: String) {
    voiceWatchdogJob?.cancel()
    voiceWatchdogJob =
      viewModelScope.launch {
        delay(18_000L)
        _uiState.update { state ->
          if (state.voiceCall.phase == VoiceCallPhase.ACTIVE && !state.voiceCall.webSessionReady) {
            state.copy(
              voiceCall =
                state.voiceCall.copy(
                  statusText = "Tap Open Web",
                  errorMessage = "Auto-connect timed out. Tap 'Open Web' to start voice on Muse.",
                ),
            )
          } else {
            state
          }
        }
      }

    voiceKeepAliveJob?.cancel()
    voiceKeepAliveJob =
      viewModelScope.launch {
        while (_uiState.value.voiceCall.phase == VoiceCallPhase.ACTIVE) {
          delay(25_000L)
          if (_uiState.value.voiceCall.phase != VoiceCallPhase.ACTIVE) break
          runCatching { repo.keepVoiceCallAlive(vmId) }
        }
      }

    voiceTranscriptPollJob?.cancel()
    voiceTranscriptPollJob =
      viewModelScope.launch {
        while (_uiState.value.voiceCall.phase == VoiceCallPhase.ACTIVE) {
          delay(2_500L)
          if (_uiState.value.voiceCall.phase != VoiceCallPhase.ACTIVE) break
          runCatching {
            val activeSid = _uiState.value.activeSessionId
            val (maxSeq, msgs) = repo.fetchHistory(sessionId = activeSid, limit = 30)
            _uiState.update { state ->
              if (state.activeSessionId != activeSid || msgs.isEmpty()) {
                state
              } else if (maxSeq > state.lastHistorySeq || msgs.size != state.messages.size) {
                state.copy(
                  messages = msgs,
                  lastHistorySeq = maxOf(state.lastHistorySeq, maxSeq),
                )
              } else {
                state
              }
            }
          }
        }
      }
  }

  fun endLiveVoiceCall() {
    voiceKeepAliveJob?.cancel()
    voiceTranscriptPollJob?.cancel()
    voiceWatchdogJob?.cancel()
    _uiState.update {
      it.copy(
        voiceCall = VoiceCallUiState(phase = VoiceCallPhase.IDLE),
      )
    }
    refreshCurrentHistory()
  }

  fun toggleVoiceMicMuted() {
    _uiState.update { state ->
      val nextMuted = !state.voiceCall.isMicMuted
      state.copy(
        voiceCall =
          state.voiceCall.copy(
            isMicMuted = nextMuted,
            statusText = if (nextMuted) "Mic muted" else if (state.voiceCall.webSessionReady) "Live" else state.voiceCall.statusText,
          ),
      )
    }
  }

  fun toggleVoiceSpeaker() {
    _uiState.update { state ->
      state.copy(
        voiceCall =
          state.voiceCall.copy(
            isSpeakerOn = !state.voiceCall.isSpeakerOn,
          ),
      )
    }
  }

  fun setWebCallSheetVisible(visible: Boolean) {
    _uiState.update { state ->
      if (state.voiceCall.phase == VoiceCallPhase.IDLE) return@update state
      state.copy(
        voiceCall = state.voiceCall.copy(showWebCallSheet = visible),
      )
    }
  }

  fun onWebVoiceStateChanged(ready: Boolean, statusText: String) {
    if (ready) {
      voiceWatchdogJob?.cancel()
    }
    _uiState.update { state ->
      if (state.voiceCall.phase == VoiceCallPhase.IDLE) return@update state
      state.copy(
        voiceCall =
          state.voiceCall.copy(
            webSessionReady = ready,
            errorMessage = if (ready) null else state.voiceCall.errorMessage,
            statusText =
              if (state.voiceCall.isMicMuted && ready) "Mic muted"
              else statusText,
          ),
      )
    }
  }

  fun onWebVoiceError(message: String) {
    voiceWatchdogJob?.cancel()
    _uiState.update { state ->
      if (state.voiceCall.phase == VoiceCallPhase.IDLE) return@update state
      state.copy(
        voiceCall =
          state.voiceCall.copy(
            phase = VoiceCallPhase.ERROR,
            showWebCallSheet = false,
            statusText = "Call error",
            errorMessage = message.ifBlank { "Live voice failed to connect." },
          ),
      )
    }
  }

  fun resetAndDisconnect() {
    connectJob?.cancel()
    searchJob?.cancel()
    eventObserverJob?.cancel()
    voiceKeepAliveJob?.cancel()
    voiceTranscriptPollJob?.cancel()
    voiceWatchdogJob?.cancel()
    repo.disconnect(clearBootstrapCache = true)
    authRepository.clearPersistedWorkspaceSnapshot()
    _uiState.value = MuseWorkspaceUiState(appearanceMode = authRepository.getAppearanceMode())
  }

  override fun onCleared() {
    super.onCleared()
    eventObserverJob?.cancel()
    voiceKeepAliveJob?.cancel()
    voiceTranscriptPollJob?.cancel()
    voiceWatchdogJob?.cancel()
    repo.disconnect(clearBootstrapCache = false)
  }

  fun clearWorkspaceError() {
    _uiState.update { it.copy(workspaceError = null) }
  }

  fun clearSnackMessage() {
    _uiState.update { it.copy(snackMessage = null) }
  }

  fun selectTab(tab: MuseNavTab) {
    _uiState.update { it.copy(activeTab = tab, workspaceError = null) }
    val requiresVmSession =
      tab == MuseNavTab.CHAT ||
        tab == MuseNavTab.FEED ||
        tab == MuseNavTab.IDEAS ||
        tab == MuseNavTab.GOALS ||
        tab == MuseNavTab.SPACES ||
        tab == MuseNavTab.TASKS ||
        tab == MuseNavTab.SETTINGS
    if (requiresVmSession && (_uiState.value.vmPhase == VmConnectionPhase.SESSION_EXPIRED || !authRepository.hasActiveSessionCookie())) {
      handleSessionExpiredIfApplicable(
        HatchBootstrapException("Muse session expired (HTTP 401). Please sign in again.", isSessionExpired = true)
      )
      return
    }
    when (tab) {
      MuseNavTab.CHAT -> {
        if (_uiState.value.vmPhase == VmConnectionPhase.DISCONNECTED) {
          connectWorkspace()
        } else if (_uiState.value.vmPhase == VmConnectionPhase.CONNECTED) {
          refreshSessions()
          refreshCurrentHistory()
        }
      }
      MuseNavTab.FEED -> if (_uiState.value.feedItems.isEmpty()) loadFeed()
      MuseNavTab.IDEAS -> if (_uiState.value.ideaItems.isEmpty()) loadIdeas()
      MuseNavTab.GOALS -> if (_uiState.value.goalItems.isEmpty()) loadGoals()
      MuseNavTab.SPACES -> if (_uiState.value.spaceItems.isEmpty()) loadSpaces()
      MuseNavTab.TASKS -> loadTasksAndActivity()
      MuseNavTab.TEMP_MAIL -> Unit
      MuseNavTab.AUTO_REFER -> Unit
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
        if (_uiState.value.vmPhase != VmConnectionPhase.CONNECTED) {
          _uiState.update { it.copy(agentActivityText = "Reconnecting to Muse VM…") }
          repo.connectAndRegister()
          startIncomingChatObserver()
        }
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
        runCatching { loadSessionsInternal(showError = false) }
        _uiState.update { state ->
          val existingIds = state.messages.map { it.id }.toHashSet()
          val existingImgs = state.messages.mapNotNull { it.imageUrl }.toHashSet()
          val extraReplies =
            replies.filter { r ->
              !existingIds.contains(r.id) && (r.imageUrl == null || !existingImgs.contains(r.imageUrl))
            }
          when {
            extraReplies.isNotEmpty() ->
              state.copy(
                messages = state.messages + extraReplies,
                lastHistorySeq = maxOf(state.lastHistorySeq, extraReplies.maxOf { it.seq }),
              )
            replies.isEmpty() && state.streamingReplyText.isNotBlank() -> {
              val fallbackMsg =
                ChatMessageItem(
                  id = "stream_${System.currentTimeMillis()}",
                  seq = state.lastHistorySeq + 1,
                  isUser = false,
                  text = state.streamingReplyText,
                  timestampMs = System.currentTimeMillis(),
                )
              state.copy(messages = state.messages + fallbackMsg)
            }
            else -> state
          }
        }
      } catch (e: Throwable) {
        if (!handleSessionExpiredIfApplicable(e)) {
          _uiState.update {
            it.copy(
              workspaceError = "Message failed: ${e.message ?: e.toString()}",
            )
          }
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

  private suspend fun loadSessionsInternal(showError: Boolean = true) {
    _uiState.update { it.copy(isLoadingSessions = true) }
    try {
      val list = repo.listSessions()
      _uiState.update { it.copy(sessions = list, isLoadingSessions = false) }
      persistWorkspaceSnapshot()
    } catch (e: Throwable) {
      if (!handleSessionExpiredIfApplicable(e)) {
        _uiState.update {
          it.copy(
            isLoadingSessions = false,
            workspaceError = if (showError) (it.workspaceError ?: "Failed to load chats: ${e.message}") else it.workspaceError,
          )
        }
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
      if (sessionId == null) {
        persistWorkspaceSnapshot()
      }
    } catch (e: Throwable) {
      if (!handleSessionExpiredIfApplicable(e)) {
        _uiState.update {
          it.copy(
            isLoadingHistory = false,
            workspaceError = "Failed loading chat history: ${e.message}",
          )
        }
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
        if (!handleSessionExpiredIfApplicable(e)) {
          _uiState.update {
            it.copy(isLoadingFeed = false, workspaceError = "Failed loading Feed: ${e.message}")
          }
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
        if (!handleSessionExpiredIfApplicable(e)) {
          _uiState.update {
            it.copy(isLoadingIdeas = false, workspaceError = "Failed loading Ideas: ${e.message}")
          }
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
        if (!handleSessionExpiredIfApplicable(e)) {
          _uiState.update {
            it.copy(isLoadingGoals = false, workspaceError = "Failed loading Goals: ${e.message}")
          }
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
    viewModelScope.launch { loadSpacesInternal(showError = true) }
  }

  private suspend fun loadSpacesInternal(showError: Boolean = true) {
    _uiState.update { it.copy(isLoadingSpaces = true) }
    try {
      val items = repo.fetchSpaces()
      _uiState.update { it.copy(spaceItems = items, isLoadingSpaces = false) }
    } catch (e: Throwable) {
      if (!handleSessionExpiredIfApplicable(e)) {
        _uiState.update {
          it.copy(
            isLoadingSpaces = false,
            workspaceError = if (showError) (it.workspaceError ?: "Failed loading Spaces: ${e.message}") else it.workspaceError,
          )
        }
      }
    }
  }

  fun loadTasksAndActivity() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingTasks = true, workspaceError = null) }
      try {
        coroutineScope {
          val tasksDef = async { repo.fetchTasksActivityAndApprovals() }
          val soulMemDef = async { runCatching { repo.fetchSoulAndMemory() }.getOrDefault(SoulMemoryOverview()) }
          val (tasks, acts, approvals) = tasksDef.await()
          val soulMem = soulMemDef.await()
          _uiState.update {
            it.copy(
              taskItems = tasks,
              activityItems = acts,
              approvalItems = approvals,
              soulMemory = soulMem,
              isLoadingTasks = false,
            )
          }
        }
      } catch (e: Throwable) {
        if (!handleSessionExpiredIfApplicable(e)) {
          _uiState.update {
            it.copy(isLoadingTasks = false, workspaceError = "Failed loading Tasks: ${e.message}")
          }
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

  fun setAppearanceMode(mode: Int) {
    val clean = mode.coerceIn(0, 2)
    authRepository.saveAppearanceMode(clean)
    _uiState.update { it.copy(appearanceMode = clean) }
  }

  private suspend fun loadOverviewInternal() {
    _uiState.update { it.copy(isLoadingOverview = true) }
    try {
      coroutineScope {
        val overviewDef = async { repo.fetchAccountOverview() }
        val stripeKeyDef = async { runCatching { repo.fetchStripePublishableKey() }.getOrNull() }
        val settingsMetaDef = async { runCatching { repo.fetchSettingsMeta() }.getOrNull() }
        val overview = overviewDef.await()
        val stripeKey = stripeKeyDef.await()
        settingsMetaDef.await()
        _uiState.update {
          it.copy(
            overview = overview,
            stripePublishableKey = stripeKey ?: it.stripePublishableKey,
            isLoadingOverview = false,
          )
        }
        persistWorkspaceSnapshot()
      }
    } catch (_: Throwable) {
      _uiState.update { it.copy(isLoadingOverview = false) }
    }
  }

  fun revealMyInviteCode() {
    if (_uiState.value.isRevealingInviteCode) return
    viewModelScope.launch {
      _uiState.update { it.copy(isRevealingInviteCode = true) }
      try {
        val updatedInvite = repo.revealInviteCode()
        _uiState.update {
          it.copy(
            overview = it.overview.copy(inviteInfo = updatedInvite),
            isRevealingInviteCode = false,
            snackMessage =
              if (updatedInvite.code.isNotBlank()) "Referral code: ${updatedInvite.code}"
              else "Referral status updated",
          )
        }
      } catch (e: Throwable) {
        _uiState.update {
          it.copy(
            isRevealingInviteCode = false,
            workspaceError = "Could not reveal invite code: ${e.message}",
          )
        }
      }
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
        if (result.success) {
          connectWorkspace(forceReconnect = true)
        } else if (_uiState.value.vmPhase == VmConnectionPhase.CONNECTED) {
          loadOverviewInternal()
        }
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
