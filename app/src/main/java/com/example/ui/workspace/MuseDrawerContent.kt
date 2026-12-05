package com.example.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.workspace.ChatSessionSummary
import com.example.network.workspace.MuseNavTab
import com.example.network.workspace.VmConnectionPhase
import com.example.ui.theme.LocalMuseExtendedColors

@Composable
fun MuseDrawerContent(
  uiState: MuseWorkspaceUiState,
  showInspectorShortcut: Boolean,
  onSelectMainChat: () -> Unit,
  onSelectTab: (MuseNavTab) -> Unit,
  onSelectChat: (ChatSessionSummary) -> Unit,
  onNewChatClick: () -> Unit,
  onRenameChatClick: (ChatSessionSummary) -> Unit,
  onTogglePinChat: (ChatSessionSummary) -> Unit,
  onDeleteChat: (ChatSessionSummary) -> Unit,
  onSearchQueryChanged: (String) -> Unit,
  onRefreshChats: () -> Unit,
  onReconnectVm: () -> Unit,
  onOpenInspector: () -> Unit,
) {
  val extended = LocalMuseExtendedColors.current

  val statusColor =
    when (uiState.vmPhase) {
      VmConnectionPhase.CONNECTED -> extended.httpSuccess
      VmConnectionPhase.CONNECTING, VmConnectionPhase.WAKING -> MaterialTheme.colorScheme.primary
      VmConnectionPhase.GEO_GATED -> extended.httpRedirect
      VmConnectionPhase.DISCONNECTED, VmConnectionPhase.SESSION_EXPIRED, VmConnectionPhase.ERROR -> extended.httpError
    }

  val displayedSideChats =
    remember(uiState.sessions, uiState.searchQuery, uiState.searchResults) {
      val q = uiState.searchQuery.trim()
      val base =
        if (q.isNotEmpty() && uiState.searchResults != null) {
          uiState.searchResults
        } else {
          uiState.sessions.filter { it.isThread }
        }
      if (q.isEmpty()) base
      else {
        val localMatches =
          uiState.sessions.filter {
            it.isThread &&
              (it.title.contains(q, ignoreCase = true) ||
                (it.lastPreview?.contains(q, ignoreCase = true) == true))
          }
        (localMatches + base).distinctBy { it.sessionId }
      }
    }

  ModalDrawerSheet(
    drawerContainerColor = MaterialTheme.colorScheme.surface,
    modifier = Modifier.width(316.dp).fillMaxHeight(),
  ) {
    Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
      // Agent Header (e.g. "Max") + Live VM status dot
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = uiState.overview.agentName.ifBlank { "Muse" },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Surface(shape = CircleShape, color = statusColor, modifier = Modifier.size(8.dp)) {}
            Text(
              text = uiState.vmStatusMessage,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        IconButton(
          onClick = {
            if (uiState.vmPhase == VmConnectionPhase.CONNECTED) onRefreshChats() else onReconnectVm()
          },
          modifier = Modifier.testTag("drawer_refresh_button"),
        ) {
          if (uiState.vmPhase == VmConnectionPhase.CONNECTING || uiState.vmPhase == VmConnectionPhase.WAKING || uiState.isLoadingSessions) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
          } else {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = stringResource(R.string.cd_refresh_chats),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        item {
          DrawerSectionHeader(stringResource(R.string.drawer_section_tabs))
        }
        item {
          DrawerNavRow(
            icon = Icons.Rounded.ChatBubble,
            label = stringResource(R.string.tab_main_chat),
            selected = uiState.activeTab == MuseNavTab.CHAT && uiState.activeSessionId == null,
            onClick = onSelectMainChat,
            testTag = "drawer_main_chat",
          )
        }
        item {
          DrawerNavRow(
            icon = Icons.Rounded.Newspaper,
            label = stringResource(R.string.tab_feed),
            selected = uiState.activeTab == MuseNavTab.FEED,
            onClick = { onSelectTab(MuseNavTab.FEED) },
            testTag = "drawer_feed",
          )
        }
        item {
          DrawerNavRow(
            icon = Icons.Rounded.Lightbulb,
            label = stringResource(R.string.tab_ideas),
            selected = uiState.activeTab == MuseNavTab.IDEAS,
            onClick = { onSelectTab(MuseNavTab.IDEAS) },
            testTag = "drawer_ideas",
          )
        }
        item {
          DrawerNavRow(
            icon = Icons.Rounded.CheckBox,
            label = stringResource(R.string.tab_goals),
            selected = uiState.activeTab == MuseNavTab.GOALS,
            onClick = { onSelectTab(MuseNavTab.GOALS) },
            testTag = "drawer_goals",
          )
        }
        item {
          DrawerNavRow(
            icon = Icons.Rounded.Schedule,
            label = stringResource(R.string.tab_tasks_activity),
            selected = uiState.activeTab == MuseNavTab.TASKS,
            onClick = { onSelectTab(MuseNavTab.TASKS) },
            testTag = "drawer_tasks",
          )
        }
        item {
          DrawerNavRow(
            icon = Icons.Rounded.Email,
            label = stringResource(R.string.tab_temp_mail),
            selected = uiState.activeTab == MuseNavTab.TEMP_MAIL,
            onClick = { onSelectTab(MuseNavTab.TEMP_MAIL) },
            testTag = "drawer_temp_mail",
          )
        }

        item {
          HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
          )
          DrawerSectionHeader(stringResource(R.string.drawer_section_spaces))
        }
        item {
          DrawerNavRow(
            icon = Icons.Rounded.AutoAwesomeMosaic,
            label =
              if (uiState.spaceItems.isNotEmpty()) "${stringResource(R.string.tab_library)} (${uiState.spaceItems.size})"
              else stringResource(R.string.tab_library),
            selected = uiState.activeTab == MuseNavTab.SPACES,
            onClick = { onSelectTab(MuseNavTab.SPACES) },
            testTag = "drawer_library",
          )
        }

        if (uiState.overview.channels.isNotEmpty()) {
          item {
            HorizontalDivider(
              modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
              color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            )
            DrawerSectionHeader(stringResource(R.string.drawer_section_channels))
          }
          items(uiState.overview.channels, key = { "ch_${it.id}" }) { ch ->
            Row(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .clickable { onSelectTab(MuseNavTab.SETTINGS) }
                  .padding(horizontal = 12.dp, vertical = 9.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Forum,
                  contentDescription = null,
                  tint = if (ch.connected) extended.httpSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = ch.name,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
              Text(
                text = if (ch.connected) "Linked" else "Off",
                style = MaterialTheme.typography.labelSmall,
                color = if (ch.connected) extended.httpSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        item {
          HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
          )
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "${stringResource(R.string.drawer_section_side_chats)} (${displayedSideChats.size})",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (uiState.isSearching) {
              CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            }
          }
        }

        if (displayedSideChats.isEmpty()) {
          item {
            Text(
              text =
                when {
                  uiState.vmPhase == VmConnectionPhase.CONNECTING -> "Loading account chats…"
                  uiState.vmPhase != VmConnectionPhase.CONNECTED -> "Connect VM to load chats"
                  uiState.searchQuery.isNotBlank() -> "No matching chats"
                  else -> "No side chats yet. Tap the compose icon below to start one."
                },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
          }
        } else {
          items(displayedSideChats, key = { "chat_${it.sessionId}" }) { chat ->
            SideChatDrawerRow(
              chat = chat,
              selected = uiState.activeTab == MuseNavTab.CHAT && uiState.activeSessionId == chat.sessionId,
              onClick = { onSelectChat(chat) },
              onRename = { onRenameChatClick(chat) },
              onTogglePin = { onTogglePinChat(chat) },
              onDelete = { onDeleteChat(chat) },
            )
          }
        }

        item {
          HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
          )
          DrawerNavRow(
            icon = Icons.Rounded.VerifiedUser,
            label = stringResource(R.string.tab_session_inspector),
            selected = uiState.activeTab == MuseNavTab.SESSION_INSPECTOR,
            onClick = { onSelectTab(MuseNavTab.SESSION_INSPECTOR) },
            testTag = "drawer_session_inspector",
          )
          DrawerNavRow(
            icon = Icons.Rounded.AutoAwesomeMosaic,
            label = "Auto Refer (অটো রেফার)",
            selected = uiState.activeTab == MuseNavTab.AUTO_REFER,
            onClick = { onSelectTab(MuseNavTab.AUTO_REFER) },
            testTag = "drawer_auto_refer",
          )
          if (showInspectorShortcut) {
            DrawerNavRow(
              icon = Icons.Rounded.Http,
              label = stringResource(R.string.nav_inspector),
              selected = false,
              onClick = onOpenInspector,
              testTag = "drawer_api_inspector",
            )
          }
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

      // Bottom bar matching Muse screenshot: [Settings] [  Search  ] [New Chat]
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          modifier = Modifier.size(44.dp),
        ) {
          IconButton(
            onClick = { onSelectTab(MuseNavTab.SETTINGS) },
            modifier = Modifier.testTag("drawer_settings_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Settings,
              contentDescription = stringResource(R.string.tab_settings),
              tint = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(20.dp),
            )
          }
        }

        Surface(
          shape = RoundedCornerShape(999.dp),
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
          modifier = Modifier.weight(1f).height(44.dp),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Search,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(18.dp),
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
              if (uiState.searchQuery.isEmpty()) {
                Text(
                  text = stringResource(R.string.drawer_search_placeholder),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              BasicTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChanged,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                  color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().testTag("drawer_search_input"),
              )
            }
          }
        }

        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
          modifier = Modifier.size(44.dp),
        ) {
          IconButton(
            onClick = onNewChatClick,
            modifier = Modifier.testTag("drawer_new_chat_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Create,
              contentDescription = stringResource(R.string.cd_new_chat),
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun DrawerSectionHeader(title: String) {
  Text(
    text = title,
    style = MaterialTheme.typography.labelSmall,
    fontWeight = FontWeight.SemiBold,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
  )
}

@Composable
private fun DrawerNavRow(
  icon: ImageVector,
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  testTag: String,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent,
    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(testTag),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun SideChatDrawerRow(
  chat: ChatSessionSummary,
  selected: Boolean,
  onClick: () -> Unit,
  onRename: () -> Unit,
  onTogglePin: () -> Unit,
  onDelete: () -> Unit,
) {
  var menuExpanded by remember { mutableStateOf(false) }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent,
    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("side_chat_${chat.sessionId}"),
  ) {
    Row(
      modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (chat.pinned) {
            Icon(
              imageVector = Icons.Rounded.PushPin,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(13.dp),
            )
          }
          Text(
            text = chat.title.ifBlank { "Untitled chat" },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        if (!chat.lastPreview.isNullOrBlank()) {
          Text(
            text = chat.lastPreview,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Box {
        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(34.dp)) {
          Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = "Chat options",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
          )
        }
        DropdownMenu(
          expanded = menuExpanded,
          onDismissRequest = { menuExpanded = false },
        ) {
          DropdownMenuItem(
            text = { Text("Rename") },
            leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
            onClick = {
              menuExpanded = false
              onRename()
            },
          )
          DropdownMenuItem(
            text = { Text(if (chat.pinned) "Unpin" else "Pin") },
            leadingIcon = { Icon(Icons.Rounded.PushPin, contentDescription = null) },
            onClick = {
              menuExpanded = false
              onTogglePin()
            },
          )
          DropdownMenuItem(
            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
            leadingIcon = {
              Icon(
                Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
              )
            },
            onClick = {
              menuExpanded = false
              onDelete()
            },
          )
        }
      }
    }
  }
}
