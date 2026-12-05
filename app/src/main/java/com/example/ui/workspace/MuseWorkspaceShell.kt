package com.example.ui.workspace

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.StoredCookie
import com.example.network.workspace.ChatSessionSummary
import com.example.network.workspace.MuseNavTab
import com.example.network.workspace.VmConnectionPhase
import com.example.network.workspace.VoiceCallPhase
import com.example.ui.AuthUiState
import com.example.ui.screens.DashboardScreen
import com.example.ui.tempmail.TempMailScreen
import com.example.ui.tempmail.TempMailUiState
import com.example.ui.tempmail.TempMailViewModel
import com.example.network.autorefer.AutoReferUiState
import com.example.ui.autorefer.AutoReferScreen
import com.example.ui.autorefer.AutoReferViewModel
import com.example.ui.theme.LocalMuseExtendedColors
import kotlinx.coroutines.launch

@Composable
fun MuseWorkspaceShell(
  authState: AuthUiState,
  workspaceState: MuseWorkspaceUiState,
  tempMailState: TempMailUiState,
  autoReferState: AutoReferUiState? = null,
  autoReferViewModel: AutoReferViewModel? = null,
  cookies: List<StoredCookie>,
  showInspectorShortcut: Boolean,
  workspaceViewModel: MuseWorkspaceViewModel,
  tempMailViewModel: TempMailViewModel,
  onRefreshPostLogin: () -> Unit,
  onSignOut: () -> Unit,
  onOpenInspector: () -> Unit,
  onDismissAuthError: () -> Unit,
) {
  val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  val extended = LocalMuseExtendedColors.current
  val imageLoader =
    remember(workspaceViewModel, context) {
      workspaceViewModel.getImageLoader(context.applicationContext)
    }

  var showNewChatDialog by rememberSaveable { mutableStateOf(false) }
  var newChatTitle by rememberSaveable { mutableStateOf("") }
  var renameTarget by rememberSaveable { mutableStateOf<String?>(null) }
  var renameTitle by rememberSaveable { mutableStateOf("") }

  val micPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        workspaceViewModel.startLiveVoiceCall()
      } else {
        Toast.makeText(
          context,
          "Microphone permission is required to talk to Muse",
          Toast.LENGTH_SHORT,
        ).show()
      }
    }

  val startOrToggleVoiceCall: () -> Unit = {
    if (workspaceState.voiceCall.phase != VoiceCallPhase.IDLE) {
      workspaceViewModel.endLiveVoiceCall()
    } else if (
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    ) {
      workspaceViewModel.startLiveVoiceCall()
    } else {
      micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
  }

  MuseVoiceAudioController(voiceCall = workspaceState.voiceCall)

  LaunchedEffect(Unit) {
    if (workspaceState.vmPhase == VmConnectionPhase.DISCONNECTED) {
      workspaceViewModel.connectWorkspace()
    }
  }

  LaunchedEffect(workspaceState.snackMessage) {
    val msg = workspaceState.snackMessage
    if (!msg.isNullOrBlank()) {
      Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
      workspaceViewModel.clearSnackMessage()
    }
  }

  if (workspaceState.voiceCall.showWebCallSheet) {
    BackHandler {
      workspaceViewModel.setWebCallSheetVisible(false)
    }
  } else if (drawerState.isOpen) {
    BackHandler {
      scope.launch { drawerState.close() }
    }
  } else if (workspaceState.activeTab != MuseNavTab.CHAT) {
    BackHandler {
      workspaceViewModel.selectTab(MuseNavTab.CHAT)
    }
  }

  if (workspaceState.showRedeemDialog) {
    RedeemReferralCodeDialog(
      workspaceState = workspaceState,
      onCloseRedeemDialog = workspaceViewModel::closeRedeemDialog,
      onRedeemCode = workspaceViewModel::redeemReferralCode,
      onRevealInviteCode = workspaceViewModel::revealMyInviteCode,
    )
  }

  if (showNewChatDialog) {
    AlertDialog(
      onDismissRequest = { showNewChatDialog = false },
      title = { Text("Create new chat") },
      text = {
        OutlinedTextField(
          value = newChatTitle,
          onValueChange = { newChatTitle = it },
          label = { Text("Title (optional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("new_chat_title_input"),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            val title = newChatTitle
            newChatTitle = ""
            showNewChatDialog = false
            workspaceViewModel.createNewChat(title)
            scope.launch { drawerState.close() }
          },
          modifier = Modifier.testTag("confirm_new_chat_button"),
        ) {
          Text("Create")
        }
      },
      dismissButton = {
        TextButton(onClick = { showNewChatDialog = false }) {
          Text("Cancel")
        }
      },
    )
  }

  if (renameTarget != null) {
    AlertDialog(
      onDismissRequest = { renameTarget = null },
      title = { Text("Rename chat") },
      text = {
        OutlinedTextField(
          value = renameTitle,
          onValueChange = { renameTitle = it },
          label = { Text("Chat title") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            val sid = renameTarget
            val title = renameTitle
            renameTarget = null
            if (sid != null) {
              workspaceViewModel.renameChat(sid, title)
            }
          }
        ) {
          Text("Save")
        }
      },
      dismissButton = {
        TextButton(onClick = { renameTarget = null }) {
          Text("Cancel")
        }
      },
    )
  }

  val statusDotColor =
    when (workspaceState.vmPhase) {
      VmConnectionPhase.CONNECTED -> extended.httpSuccess
      VmConnectionPhase.CONNECTING, VmConnectionPhase.WAKING -> MaterialTheme.colorScheme.primary
      VmConnectionPhase.GEO_GATED -> extended.httpRedirect
      VmConnectionPhase.DISCONNECTED, VmConnectionPhase.SESSION_EXPIRED, VmConnectionPhase.ERROR -> extended.httpError
    }

  ModalNavigationDrawer(
    drawerState = drawerState,
    drawerContent = {
      MuseDrawerContent(
        uiState = workspaceState,
        showInspectorShortcut = showInspectorShortcut,
        onSelectMainChat = {
          workspaceViewModel.selectMainChat()
          scope.launch { drawerState.close() }
        },
        onSelectTab = { tab ->
          workspaceViewModel.selectTab(tab)
          scope.launch { drawerState.close() }
        },
        onSelectChat = { chat ->
          workspaceViewModel.selectChatSession(chat)
          scope.launch { drawerState.close() }
        },
        onNewChatClick = {
          newChatTitle = ""
          showNewChatDialog = true
        },
        onRenameChatClick = { chat: ChatSessionSummary ->
          renameTarget = chat.sessionId
          renameTitle = chat.title
        },
        onTogglePinChat = workspaceViewModel::togglePinChat,
        onDeleteChat = { chat -> workspaceViewModel.deleteChat(chat.sessionId) },
        onSearchQueryChanged = workspaceViewModel::onSearchQueryChanged,
        onRefreshChats = workspaceViewModel::refreshSessions,
        onReconnectVm = { workspaceViewModel.connectWorkspace(forceReconnect = true) },
        onOpenInspector = {
          scope.launch { drawerState.close() }
          onOpenInspector()
        },
      )
    },
  ) {
    Scaffold(
      topBar = {
        Surface(
          color = MaterialTheme.colorScheme.surface,
          tonalElevation = 1.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          if (workspaceState.activeTab == MuseNavTab.CHAT) {
            Column(modifier = Modifier.fillMaxWidth()) {
              // Row 1: Chat title and refresh icon
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.CheckBox,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                  )
                  Text(
                    text =
                      if (workspaceState.activeSessionId == null) {
                        "Chat — ${workspaceState.overview.agentName.ifBlank { "Muse" }}"
                      } else {
                        workspaceState.activeSessionTitle
                      },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                  val isCallActive = workspaceState.voiceCall.phase != VoiceCallPhase.IDLE
                  IconButton(
                    onClick = startOrToggleVoiceCall,
                    modifier = Modifier.size(36.dp).testTag("topbar_voice_call_button"),
                  ) {
                    Icon(
                      imageVector = if (isCallActive) Icons.Rounded.CallEnd else Icons.Rounded.Call,
                      contentDescription = stringResource(R.string.cd_talk_to_muse),
                      tint = if (isCallActive) Color(0xFFD93025) else MaterialTheme.colorScheme.onSurface,
                      modifier = Modifier.size(20.dp),
                    )
                  }
                  IconButton(
                    onClick = { workspaceViewModel.refreshSessions() },
                    modifier = Modifier.size(36.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Refresh,
                      contentDescription = "Refresh chat",
                      tint = MaterialTheme.colorScheme.onSurface,
                      modifier = Modifier.size(20.dp),
                    )
                  }
                }
              }

              // Row 2: Official floating avatar bar
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                // Left: Hamburger menu
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  shadowElevation = 1.dp,
                  modifier = Modifier.size(48.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    IconButton(
                      onClick = { scope.launch { drawerState.open() } },
                      modifier = Modifier.testTag("open_drawer_button"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = "Open sidebar",
                        tint = MaterialTheme.colorScheme.onSurface,
                      )
                    }
                    Surface(
                      shape = CircleShape,
                      color = statusDotColor,
                      modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(8.dp),
                    ) {}
                  }
                }

                // Center: Mascot plush avatar with name pill
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  modifier =
                    Modifier.clickable { workspaceViewModel.selectTab(MuseNavTab.SETTINGS) },
                ) {
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.size(52.dp),
                  ) {
                    val avatarUrl = workspaceState.overview.avatarUrl
                    if (avatarUrl.isNotBlank()) {
                      coil.compose.SubcomposeAsyncImage(
                        model = coil.request.ImageRequest.Builder(LocalContext.current).data(avatarUrl).crossfade(true).build(),
                        imageLoader = imageLoader,
                        contentDescription = "Muse Mascot",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                        error = {
                          androidx.compose.foundation.Image(
                            painter = painterResource(R.drawable.ic_muse_avatar),
                            contentDescription = "Muse Mascot",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                          )
                        }
                      )
                    } else {
                      androidx.compose.foundation.Image(
                        painter = painterResource(R.drawable.ic_muse_avatar),
                        contentDescription = "Muse Mascot",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                      )
                    }
                  }
                  Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.padding(top = 2.dp),
                  ) {
                    Text(
                      text = workspaceState.overview.agentName.ifBlank { "Muse" },
                      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                      color = MaterialTheme.colorScheme.onSurface,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                    )
                  }
                }

                // Right: Gift box button with blue unread badge
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  shadowElevation = 1.dp,
                  modifier = Modifier.size(48.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    IconButton(
                      onClick = { workspaceViewModel.openRedeemDialog() },
                      modifier = Modifier.testTag("topbar_gift_button"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.CardGiftcard,
                        contentDescription = "Redeem referral code",
                        tint = MaterialTheme.colorScheme.onSurface,
                      )
                    }
                    Surface(
                      shape = CircleShape,
                      color = androidx.compose.ui.graphics.Color(0xFF1877F2),
                      modifier = Modifier.align(Alignment.TopEnd).padding(9.dp).size(9.dp),
                    ) {}
                  }
                }
              }
            }
          } else {
            // Header for other tabs (Feed, Ideas, Goals, Settings, etc.)
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  modifier = Modifier.size(42.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    IconButton(
                      onClick = { scope.launch { drawerState.open() } },
                      modifier = Modifier.testTag("open_drawer_button"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = "Open sidebar",
                        tint = MaterialTheme.colorScheme.onSurface,
                      )
                    }
                    Surface(
                      shape = CircleShape,
                      color = statusDotColor,
                      modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(8.dp),
                    ) {}
                  }
                }

                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text =
                      when (workspaceState.activeTab) {
                        MuseNavTab.CHAT -> workspaceState.activeSessionTitle
                        MuseNavTab.FEED -> stringResource(R.string.tab_feed)
                        MuseNavTab.IDEAS -> stringResource(R.string.tab_ideas)
                        MuseNavTab.GOALS -> stringResource(R.string.tab_goals)
                        MuseNavTab.SPACES -> stringResource(R.string.tab_library)
                        MuseNavTab.TASKS -> stringResource(R.string.tab_tasks_activity)
                        MuseNavTab.TEMP_MAIL -> stringResource(R.string.tab_temp_mail)
                        MuseNavTab.AUTO_REFER -> "Auto Refer (অটো রেফার)"
                        MuseNavTab.SETTINGS -> stringResource(R.string.tab_settings)
                        MuseNavTab.SESSION_INSPECTOR -> stringResource(R.string.tab_session_inspector)
                      },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text =
                      "${workspaceState.overview.agentName.ifBlank { "Muse" }} • ${workspaceState.vmStatusMessage}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }

              Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                  onClick = { workspaceViewModel.selectTab(MuseNavTab.TASKS) },
                  modifier = Modifier.testTag("topbar_tasks_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = "Tasks & activity",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                IconButton(
                  onClick = {
                    newChatTitle = ""
                    showNewChatDialog = true
                  },
                  modifier = Modifier.testTag("topbar_new_chat_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Create,
                    contentDescription = stringResource(R.string.cd_new_chat),
                    tint = MaterialTheme.colorScheme.primary,
                  )
                }
                if (showInspectorShortcut) {
                  IconButton(
                    onClick = onOpenInspector,
                    modifier = Modifier.testTag("topbar_inspector_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Http,
                      contentDescription = stringResource(R.string.cd_open_inspector),
                      tint = MaterialTheme.colorScheme.primary,
                    )
                  }
                }
              }
            }
          }
        }
      },
      bottomBar = {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          NavigationBarItem(
            selected = workspaceState.activeTab == MuseNavTab.CHAT,
            onClick = { workspaceViewModel.selectTab(MuseNavTab.CHAT) },
            icon = { Icon(Icons.Rounded.ChatBubble, contentDescription = null) },
            label = { Text("Chat") },
          )
          NavigationBarItem(
            selected = workspaceState.activeTab == MuseNavTab.FEED,
            onClick = { workspaceViewModel.selectTab(MuseNavTab.FEED) },
            icon = { Icon(Icons.Rounded.Newspaper, contentDescription = null) },
            label = { Text("Feed") },
          )
          NavigationBarItem(
            selected = workspaceState.activeTab == MuseNavTab.IDEAS,
            onClick = { workspaceViewModel.selectTab(MuseNavTab.IDEAS) },
            icon = { Icon(Icons.Rounded.Lightbulb, contentDescription = null) },
            label = { Text("Ideas") },
          )
          NavigationBarItem(
            selected = workspaceState.activeTab == MuseNavTab.GOALS,
            onClick = { workspaceViewModel.selectTab(MuseNavTab.GOALS) },
            icon = { Icon(Icons.Rounded.CheckBox, contentDescription = null) },
            label = { Text("Goals") },
          )
        }
      },
    ) { innerPadding ->
      Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (workspaceState.voiceCall.phase == VoiceCallPhase.ACTIVE) {
          val isSheetVisible = workspaceState.voiceCall.showWebCallSheet
          Surface(
            color = MaterialTheme.colorScheme.background,
            modifier =
              Modifier
                .fillMaxSize()
                .zIndex(if (isSheetVisible) 10f else -1f)
                .alpha(if (isSheetVisible) 1f else 0.001f),
          ) {
            Column(modifier = Modifier.fillMaxSize()) {
              if (isSheetVisible) {
                Surface(
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  tonalElevation = 2.dp,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Text(
                      text = "Live Voice — ${workspaceState.overview.agentName.ifBlank { "Muse" }}",
                      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                      TextButton(
                        onClick = { workspaceViewModel.setWebCallSheetVisible(false) },
                        modifier = Modifier.testTag("minimize_voice_web_button"),
                      ) {
                        Text("Minimize")
                      }
                      TextButton(
                        onClick = workspaceViewModel::endLiveVoiceCall,
                        modifier = Modifier.testTag("end_voice_web_button"),
                      ) {
                        Text("End", color = MaterialTheme.colorScheme.error)
                      }
                    }
                  }
                }
              }
              MuseVoiceWebEngine(
                targetUrl = workspaceState.voiceCall.targetUrl,
                agentName = workspaceState.overview.agentName,
                cookies = workspaceViewModel.getCookiesSnapshot(),
                isMicMuted = workspaceState.voiceCall.isMicMuted,
                isInteractive = isSheetVisible,
                onWebVoiceStateChanged = workspaceViewModel::onWebVoiceStateChanged,
                onWebVoiceError = workspaceViewModel::onWebVoiceError,
                modifier = Modifier.weight(1f).fillMaxWidth(),
              )
            }
          }
        }
        Surface(
          color = MaterialTheme.colorScheme.background,
          modifier = Modifier.fillMaxSize().zIndex(0f),
        ) {
          when (workspaceState.activeTab) {
          MuseNavTab.CHAT -> {
            MuseChatScreen(
              uiState = workspaceState,
              imageLoader = imageLoader,
              onComposerChange = workspaceViewModel::onComposerTextChanged,
              onSendMessage = workspaceViewModel::sendMessage,
              onNewChatClick = {
                newChatTitle = ""
                showNewChatDialog = true
              },
              onReconnectVm = { workspaceViewModel.connectWorkspace(forceReconnect = true) },
              onSignInAgain = {
                workspaceViewModel.resetAndDisconnect()
                onSignOut()
              },
              onOpenInspector = onOpenInspector,
              onDismissError = workspaceViewModel::clearWorkspaceError,
              onStartVoiceCall = startOrToggleVoiceCall,
              onEndVoiceCall = workspaceViewModel::endLiveVoiceCall,
              onToggleVoiceMute = workspaceViewModel::toggleVoiceMicMuted,
              onToggleVoiceSpeaker = workspaceViewModel::toggleVoiceSpeaker,
              onOpenVoiceWebView = { workspaceViewModel.setWebCallSheetVisible(true) },
              onRetryVoiceCall = {
                workspaceViewModel.endLiveVoiceCall()
                workspaceViewModel.startLiveVoiceCall()
              },
              onOpenRedeemDialog = workspaceViewModel::openRedeemDialog,
            )
          }
          MuseNavTab.FEED -> {
            FeedTabContent(
              items = workspaceState.feedItems,
              isLoading = workspaceState.isLoadingFeed,
              onRefresh = workspaceViewModel::loadFeed,
              onRegenerate = workspaceViewModel::regenerateFeed,
              onReact = workspaceViewModel::reactToFeedUnit,
              onDiscussInChat = { unit ->
                workspaceViewModel.selectMainChat()
                workspaceViewModel.sendMessage("Tell me more about: ${unit.title}")
              },
            )
          }
          MuseNavTab.IDEAS -> {
            IdeasTabContent(
              items = workspaceState.ideaItems,
              isLoading = workspaceState.isLoadingIdeas,
              onRefresh = workspaceViewModel::loadIdeas,
              onRunIdea = workspaceViewModel::runIdeaCard,
            )
          }
          MuseNavTab.GOALS -> {
            GoalsTabContent(
              items = workspaceState.goalItems,
              isLoading = workspaceState.isLoadingGoals,
              onRefresh = workspaceViewModel::loadGoals,
              onDeleteGoal = workspaceViewModel::deleteGoal,
            )
          }
          MuseNavTab.SPACES -> {
            SpacesTabContent(
              items = workspaceState.spaceItems,
              isLoading = workspaceState.isLoadingSpaces,
              onRefresh = workspaceViewModel::loadSpaces,
            )
          }
          MuseNavTab.TASKS -> {
            TasksTabContent(
              uiState = workspaceState,
              onRefresh = workspaceViewModel::loadTasksAndActivity,
              onToggleTask = workspaceViewModel::toggleTaskEnabled,
              onRunTask = workspaceViewModel::runTaskNow,
            )
          }
          MuseNavTab.TEMP_MAIL -> {
            TempMailScreen(
              uiState = tempMailState,
              isCurrentDestination = true,
              onSetScreenActive = tempMailViewModel::setScreenActive,
              onToggleAutoPolling = tempMailViewModel::setAutoPollingEnabled,
              onRefreshNow = tempMailViewModel::refreshActiveInbox,
              onOpenCreateModal = tempMailViewModel::openCreateModal,
              onCloseCreateModal = tempMailViewModel::closeCreateModal,
              onCreateRandom = tempMailViewModel::createRandomEmail,
              onCreateDomain = tempMailViewModel::createDomainEmail,
              onCreatePopular = tempMailViewModel::createPopularGmailEmail,
              onRefreshDomains = tempMailViewModel::loadDomains,
              onOpenSwitchModal = tempMailViewModel::openSwitchModal,
              onCloseSwitchModal = tempMailViewModel::closeSwitchModal,
              onSetSwitchFilter = tempMailViewModel::setSwitchFilter,
              onSwitchAccount = tempMailViewModel::switchAccount,
              onDeleteAccount = tempMailViewModel::deleteAccount,
              onOpenMessage = tempMailViewModel::openMessage,
              onCloseMessage = tempMailViewModel::closeMessageDetail,
              onDismissError = tempMailViewModel::clearError,
              onClearSnack = tempMailViewModel::clearSnackMessage,
            )
          }
          MuseNavTab.AUTO_REFER -> {
            if (autoReferViewModel != null && autoReferState != null) {
              AutoReferScreen(
                uiState = autoReferState,
                onReferralCodeChange = autoReferViewModel::onReferralCodeChanged,
                onTargetCountChange = autoReferViewModel::onTargetCountChanged,
                onSelectPresetCount = autoReferViewModel::onSelectPresetCount,
                onSelectMailMode = autoReferViewModel::onSelectMailMode,
                onUseMyInviteCode = autoReferViewModel::useMyInviteCode,
                onStartAutoRefer = autoReferViewModel::startAutoRefer,
                onStopAutoRefer = autoReferViewModel::stopAutoRefer,
                onClearLogs = autoReferViewModel::clearLogs,
                onDismissError = autoReferViewModel::dismissError,
              )
            }
          }
          MuseNavTab.SETTINGS -> {
            MuseSettingsScreen(
              authState = authState,
              workspaceState = workspaceState,
              onBackToChat = { workspaceViewModel.selectTab(MuseNavTab.CHAT) },
              onRefreshOverview = workspaceViewModel::loadOverview,
              onReconnectVm = { workspaceViewModel.connectWorkspace(forceReconnect = true) },
              onOpenSessionInspector = { workspaceViewModel.selectTab(MuseNavTab.SESSION_INSPECTOR) },
              onOpenApiInspector = onOpenInspector,
              onOpenRedeemDialog = workspaceViewModel::openRedeemDialog,
              onRevealInviteCode = workspaceViewModel::revealMyInviteCode,
              onAppearanceModeChange = workspaceViewModel::setAppearanceMode,
              onStartVoiceCall = startOrToggleVoiceCall,
              onOpenAutoRefer = { workspaceViewModel.selectTab(MuseNavTab.AUTO_REFER) },
              onSignOut = {
                workspaceViewModel.resetAndDisconnect()
                onSignOut()
              },
            )
          }
          MuseNavTab.SESSION_INSPECTOR -> {
            DashboardScreen(
              uiState = authState,
              cookies = cookies,
              showInspectorButton = showInspectorShortcut,
              onRefreshPostLogin = onRefreshPostLogin,
              onSignOut = {
                workspaceViewModel.resetAndDisconnect()
                onSignOut()
              },
              onOpenInspector = onOpenInspector,
              onDismissError = onDismissAuthError,
            )
          }
        }
        }
      }
    }
  }
}
