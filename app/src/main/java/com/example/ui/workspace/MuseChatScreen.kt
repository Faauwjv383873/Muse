package com.example.ui.workspace

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.network.workspace.ChatMessageItem
import com.example.network.workspace.VmConnectionPhase
import com.example.network.workspace.VoiceCallPhase
import com.example.ui.theme.LocalMuseExtendedColors

/**
 * Custom modifier that draws a dashed / dotted outline around a rounded rectangle,
 * matching the Muse app's `button_style: "dotted_lines"` design spec.
 */
fun Modifier.dashedBorder(
  strokeWidth: Dp = 1.dp,
  color: Color,
  cornerRadius: Dp = 14.dp,
  dashLength: Dp = 6.dp,
  gapLength: Dp = 4.dp,
): Modifier =
  this.drawBehind {
    val stroke =
      Stroke(
        width = strokeWidth.toPx(),
        pathEffect =
          PathEffect.dashPathEffect(
            floatArrayOf(dashLength.toPx(), gapLength.toPx()),
            0f,
          ),
      )
    drawRoundRect(
      color = color,
      size = size,
      cornerRadius = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx()),
      style = stroke,
    )
  }

@Composable
fun MuseChatScreen(
  uiState: MuseWorkspaceUiState,
  imageLoader: ImageLoader,
  onComposerChange: (String) -> Unit,
  onSendMessage: (String?) -> Unit,
  onNewChatClick: () -> Unit,
  onReconnectVm: () -> Unit,
  onSignInAgain: () -> Unit = {},
  onOpenInspector: () -> Unit,
  onDismissError: () -> Unit,
  onStartVoiceCall: () -> Unit,
  onEndVoiceCall: () -> Unit,
  onToggleVoiceMute: () -> Unit,
  onToggleVoiceSpeaker: () -> Unit,
  onOpenVoiceWebView: () -> Unit = {},
  onRetryVoiceCall: () -> Unit = {},
  onOpenRedeemDialog: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val listState = rememberLazyListState()
  var fullScreenImageUrl by rememberSaveable { mutableStateOf<String?>(null) }
  var fullScreenImageTitle by rememberSaveable { mutableStateOf("") }
  var fullScreenRetryNonce by remember(fullScreenImageUrl) { mutableIntStateOf(0) }

  LaunchedEffect(uiState.messages.size, uiState.streamingReplyText, uiState.isSendingMessage) {
    val totalCount = uiState.messages.size + (if (uiState.isSendingMessage) 1 else 0)
    if (totalCount > 0) {
      listState.animateScrollToItem(totalCount - 1)
    }
  }

  // Full-screen image preview dialog
  if (fullScreenImageUrl != null) {
    AlertDialog(
      onDismissRequest = { fullScreenImageUrl = null },
      title = {
        Text(
          text = fullScreenImageTitle.ifBlank { "Muse Generated Image" },
          style = MaterialTheme.typography.titleMedium,
        )
      },
      text = {
        Column(
          modifier = Modifier.fillMaxWidth(),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          SubcomposeAsyncImage(
            model =
              ImageRequest.Builder(context)
                .data(fullScreenImageUrl)
                .setParameter("retry", fullScreenRetryNonce)
                .crossfade(true)
                .build(),
            imageLoader = imageLoader,
            contentDescription = fullScreenImageTitle,
            contentScale = ContentScale.Fit,
            modifier =
              Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .clip(RoundedCornerShape(12.dp)),
            loading = {
              Box(
                modifier = Modifier.fillMaxWidth().height(200.dp),
                contentAlignment = Alignment.Center,
              ) {
                CircularProgressIndicator()
              }
            },
            error = {
              Column(
                modifier = Modifier.fillMaxWidth().height(160.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
              ) {
                Text(
                  text = "Unable to load image",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { fullScreenRetryNonce++ }) {
                  Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Retry")
                }
              }
            },
          )
        }
      },
      confirmButton = {
        TextButton(
          onClick = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Image URL", fullScreenImageUrl ?: ""))
            Toast.makeText(context, "Image URL copied to clipboard", Toast.LENGTH_SHORT).show()
          }
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Copy Link")
        }
      },
      dismissButton = {
        TextButton(onClick = { fullScreenImageUrl = null }) {
          Text("Close")
        }
      },
    )
  }

  Column(modifier = modifier.fillMaxSize()) {
    // Error / connection status banner
    if (uiState.vmPhase != VmConnectionPhase.CONNECTED || !uiState.workspaceError.isNullOrBlank()) {
      VmStatusBanner(
        uiState = uiState,
        onReconnect = onReconnectVm,
        onSignInAgain = onSignInAgain,
        onOpenRedeemDialog = onOpenRedeemDialog,
        onOpenInspector = onOpenInspector,
        onDismissError = onDismissError,
      )
    }

    // Message transcript
    Box(
      modifier = Modifier.weight(1f).fillMaxWidth(),
      contentAlignment = Alignment.Center,
    ) {
      if (uiState.isLoadingHistory && uiState.messages.isEmpty()) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          CircularProgressIndicator()
          Text(
            text = "Loading ${uiState.activeSessionTitle}…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else if (uiState.messages.isEmpty() && !uiState.isSendingMessage) {
        Column(
          modifier = Modifier.padding(28.dp).widthIn(max = 440.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text =
              if (uiState.activeSessionId == null) {
                "Start talking with ${uiState.overview.agentName.ifBlank { "Muse" }}"
              } else {
                uiState.activeSessionTitle
              },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              if (uiState.vmPhase == VmConnectionPhase.CONNECTED) {
                "Connected directly to your personal Muse VM over Noise XX. Send any message below."
              } else {
                "Waiting for personal VM connection (requires active US/CA session)."
              },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        LazyColumn(
          state = listState,
          modifier = Modifier.fillMaxSize().testTag("chat_message_list"),
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          items(uiState.messages, key = { it.id }) { msg ->
            ChatMessageRow(
              msg = msg,
              imageLoader = imageLoader,
              onQuickReply = { optionText -> onSendMessage(optionText) },
              onViewImage = { url, title ->
                fullScreenImageUrl = url
                fullScreenImageTitle = title
              },
            )
          }
          if (uiState.isSendingMessage) {
            item(key = "streaming_bubble") {
              StreamingAssistantRow(
                activityText = uiState.agentActivityText,
                partialText = uiState.streamingReplyText,
              )
            }
          }
        }
      }

      if (uiState.voiceCall.phase != VoiceCallPhase.IDLE) {
        MuseFloatingAvatarCard(
          voiceCall = uiState.voiceCall,
          agentName = uiState.overview.agentName,
          onToggleSpeaker = onToggleVoiceSpeaker,
          onToggleMute = onToggleVoiceMute,
          onEndCall = onEndVoiceCall,
          onOpenWebView = onOpenVoiceWebView,
          onRetryCall = onRetryVoiceCall,
          modifier =
            Modifier
              .align(Alignment.BottomEnd)
              .padding(end = 14.dp, bottom = 12.dp),
        )
      }
    }

    // Bottom Composer matching Muse app screenshot: (+) [ Message ] (Send/Mic)
    Surface(
      color = MaterialTheme.colorScheme.background,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          modifier = Modifier.size(46.dp),
        ) {
          IconButton(
            onClick = onNewChatClick,
            modifier = Modifier.testTag("composer_new_chat_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Add,
              contentDescription = stringResource(R.string.cd_new_chat),
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
        }

        Surface(
          shape = RoundedCornerShape(24.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.weight(1f),
        ) {
          Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
          ) {
            if (uiState.composerText.isEmpty()) {
              Text(
                text = stringResource(R.string.chat_composer_placeholder),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            BasicTextField(
              value = uiState.composerText,
              onValueChange = onComposerChange,
              maxLines = 5,
              textStyle =
                MaterialTheme.typography.bodyLarge.copy(
                  color = MaterialTheme.colorScheme.onSurface,
                ),
              cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
              modifier = Modifier.fillMaxWidth().testTag("chat_composer_input"),
            )
          }
        }

        val hasText = uiState.composerText.isNotBlank()
        val isVoiceActive = uiState.voiceCall.phase != VoiceCallPhase.IDLE
        val canSend =
          hasText &&
            !uiState.isSendingMessage &&
            uiState.vmPhase != VmConnectionPhase.GEO_GATED
        val canToggleVoice =
          !hasText &&
            !uiState.isSendingMessage &&
            (isVoiceActive || uiState.vmPhase != VmConnectionPhase.GEO_GATED)

        Surface(
          shape = CircleShape,
          color =
            when {
              canSend -> MaterialTheme.colorScheme.primary
              isVoiceActive && !hasText -> Color(0xFFFEE2E2)
              else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
          modifier = Modifier.size(46.dp),
        ) {
          IconButton(
            onClick = {
              if (canSend) {
                onSendMessage(null)
              } else if (canToggleVoice) {
                if (isVoiceActive) onEndVoiceCall() else onStartVoiceCall()
              }
            },
            enabled = canSend || canToggleVoice,
            modifier = Modifier.testTag("chat_send_button"),
          ) {
            if (uiState.isSendingMessage) {
              CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary,
              )
            } else if (hasText) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.Send,
                contentDescription = stringResource(R.string.cd_send_message),
                tint =
                  if (canSend) MaterialTheme.colorScheme.onPrimary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = stringResource(R.string.cd_talk_to_muse),
                tint =
                  if (isVoiceActive) Color(0xFFD93025)
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ChatMessageRow(
  msg: ChatMessageItem,
  imageLoader: ImageLoader,
  onQuickReply: (String) -> Unit,
  onViewImage: (String, String) -> Unit,
) {
  val context = LocalContext.current
  var menuExpanded by remember { mutableStateOf(false) }

  if (msg.isUser) {
    // User message bubble: sky blue background, aligned to end
    Column(
      modifier = Modifier.fillMaxWidth(),
      horizontalAlignment = Alignment.End,
    ) {
      Surface(
        shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp),
        color = Color(0xFFD2E8FF),
        modifier = Modifier.widthIn(max = 310.dp),
      ) {
        SelectionContainer {
          Text(
            text = msg.text,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF0F1E2E),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          )
        }
      }

      // Three-dots menu under message
      Box {
        IconButton(
          onClick = { menuExpanded = true },
          modifier = Modifier.size(28.dp).padding(top = 2.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.MoreHoriz,
            contentDescription = "Message options",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(16.dp),
          )
        }
        DropdownMenu(
          expanded = menuExpanded,
          onDismissRequest = { menuExpanded = false },
        ) {
          DropdownMenuItem(
            text = { Text("Copy text") },
            onClick = {
              val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
              cm.setPrimaryClip(ClipData.newPlainText("Chat Message", msg.text))
              Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
              menuExpanded = false
            },
            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
          )
        }
      }
    }
  } else {
    // Assistant message bubble: neutral container, aligned to start
    Column(
      modifier = Modifier.fillMaxWidth(),
      horizontalAlignment = Alignment.Start,
    ) {
      Surface(
        shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.widthIn(max = 340.dp),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          // Render generated image if present
          if (msg.imageUrl != null) {
            var retryNonce by remember(msg.id, msg.imageUrl) { mutableIntStateOf(0) }
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.surfaceContainerHighest,
              modifier =
                Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(14.dp))
                  .clickable { onViewImage(msg.imageUrl, msg.text) }
                  .testTag("chat_image_card"),
            ) {
              Box(modifier = Modifier.fillMaxWidth()) {
                SubcomposeAsyncImage(
                  model =
                    ImageRequest.Builder(context)
                      .data(msg.imageUrl)
                      .setParameter("retry", retryNonce)
                      .crossfade(true)
                      .build(),
                  imageLoader = imageLoader,
                  contentDescription = msg.text.ifBlank { "Muse Image" },
                  contentScale = ContentScale.FillWidth,
                  modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 340.dp),
                  loading = {
                    Box(
                      modifier = Modifier.fillMaxWidth().height(180.dp),
                      contentAlignment = Alignment.Center,
                    ) {
                      CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                  },
                  error = {
                    Box(
                      modifier = Modifier.fillMaxWidth().height(140.dp),
                      contentAlignment = Alignment.Center,
                    ) {
                      Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                      ) {
                        Icon(
                          imageVector = Icons.Rounded.BrokenImage,
                          contentDescription = null,
                          tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                          text = "Could not load image",
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                          onClick = { retryNonce++ },
                          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        ) {
                          Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                          Spacer(Modifier.width(4.dp))
                          Text("Retry", style = MaterialTheme.typography.labelSmall)
                        }
                      }
                    }
                  },
                )
                // Expand button overlay
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                  modifier =
                    Modifier
                      .align(Alignment.TopEnd)
                      .padding(8.dp)
                      .size(28.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      imageVector = Icons.Rounded.OpenInFull,
                      contentDescription = "Expand image",
                      modifier = Modifier.size(14.dp),
                      tint = MaterialTheme.colorScheme.onSurface,
                    )
                  }
                }
              }
            }
          }

          // Message text
          if (msg.text.isNotBlank()) {
            SelectionContainer {
              Text(
                text = msg.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }

          // Widget options: Full-width dotted border buttons
          if (msg.quickReplies.isNotEmpty()) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              msg.quickReplies.forEach { opt ->
                Surface(
                  shape = RoundedCornerShape(14.dp),
                  color = Color.Transparent,
                  modifier =
                    Modifier
                      .fillMaxWidth()
                      .dashedBorder(
                        strokeWidth = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                        cornerRadius = 14.dp,
                      )
                      .clip(RoundedCornerShape(14.dp))
                      .clickable { onQuickReply(opt.text) }
                      .testTag("widget_option_${opt.text}"),
                ) {
                  Box(
                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                  ) {
                    Text(
                      text = opt.text,
                      style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                  }
                }
              }
            }
          }
        }
      }

      // Three-dots menu under assistant message
      Box {
        IconButton(
          onClick = { menuExpanded = true },
          modifier = Modifier.size(28.dp).padding(top = 2.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.MoreHoriz,
            contentDescription = "Message options",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(16.dp),
          )
        }
        DropdownMenu(
          expanded = menuExpanded,
          onDismissRequest = { menuExpanded = false },
        ) {
          DropdownMenuItem(
            text = { Text("Copy text") },
            onClick = {
              val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
              cm.setPrimaryClip(ClipData.newPlainText("Chat Message", msg.text))
              Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
              menuExpanded = false
            },
            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
          )
          if (msg.imageUrl != null) {
            DropdownMenuItem(
              text = { Text("View image full size") },
              onClick = {
                onViewImage(msg.imageUrl, msg.text)
                menuExpanded = false
              },
              leadingIcon = { Icon(Icons.Rounded.OpenInFull, contentDescription = null) },
            )
            DropdownMenuItem(
              text = { Text("Copy image link") },
              onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Image URL", msg.imageUrl))
                Toast.makeText(context, "Image link copied", Toast.LENGTH_SHORT).show()
                menuExpanded = false
              },
              leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun StreamingAssistantRow(
  activityText: String,
  partialText: String,
) {
  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
      Text(
        text = activityText.ifBlank { "Muse is thinking…" },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
      )
    }
    if (partialText.isNotBlank()) {
      Surface(
        shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.widthIn(max = 340.dp),
      ) {
        Text(
          text = partialText,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.padding(14.dp),
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VmStatusBanner(
  uiState: MuseWorkspaceUiState,
  onReconnect: () -> Unit,
  onSignInAgain: () -> Unit = {},
  onOpenRedeemDialog: () -> Unit,
  onOpenInspector: () -> Unit,
  onDismissError: () -> Unit,
) {
  val context = LocalContext.current
  val extended = LocalMuseExtendedColors.current
  val isError = uiState.vmPhase == VmConnectionPhase.ERROR || uiState.vmPhase == VmConnectionPhase.SESSION_EXPIRED || !uiState.workspaceError.isNullOrBlank()
  val accent =
    when (uiState.vmPhase) {
      VmConnectionPhase.GEO_GATED -> extended.httpRedirect
      VmConnectionPhase.CONNECTING, VmConnectionPhase.WAKING -> MaterialTheme.colorScheme.primary
      else -> if (isError) extended.httpError else MaterialTheme.colorScheme.primary
    }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (uiState.vmPhase == VmConnectionPhase.CONNECTING || uiState.vmPhase == VmConnectionPhase.WAKING) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = accent)
        } else {
          Icon(
            imageVector = Icons.Rounded.CloudOff,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp),
          )
        }
        Text(
          text = uiState.workspaceError ?: uiState.vmStatusMessage,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        )
      }
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (uiState.vmPhase == VmConnectionPhase.GEO_GATED) {
          Button(
            onClick = onOpenRedeemDialog,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.testTag("banner_redeem_invite_button"),
          ) {
            Text("Redeem Invite Code", style = MaterialTheme.typography.labelMedium, maxLines = 1)
          }
        }
        if (uiState.vmPhase == VmConnectionPhase.SESSION_EXPIRED) {
          Button(
            onClick = onSignInAgain,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.testTag("banner_sign_in_again_button"),
          ) {
            Text("Sign In Again", style = MaterialTheme.typography.labelMedium, maxLines = 1)
          }
        } else if (uiState.vmPhase != VmConnectionPhase.CONNECTING && uiState.vmPhase != VmConnectionPhase.WAKING) {
          Button(
            onClick = onReconnect,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Reconnect VM", style = MaterialTheme.typography.labelMedium, maxLines = 1)
          }
        }
        OutlinedButton(
          onClick = onOpenInspector,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
          Text("API Inspector", style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
        OutlinedButton(
          onClick = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val log =
              buildString {
                appendLine("MUSE VM STATUS REPORT")
                appendLine("Phase: ${uiState.vmPhase}")
                appendLine("Message: ${uiState.vmStatusMessage}")
                appendLine("Error: ${uiState.workspaceError ?: "None"}")
                appendLine("Active VM: ${uiState.overview.vmId}")
                appendLine("Agent: ${uiState.overview.agentName}")
                appendLine("Session: ${uiState.activeSessionId ?: "main"}")
              }
            cm.setPrimaryClip(ClipData.newPlainText("VM Status Report", log))
            Toast.makeText(context, "Full diagnostic log copied to clipboard", Toast.LENGTH_SHORT).show()
          },
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
          Spacer(Modifier.width(4.dp))
          Text("Copy Log", style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
        if (!uiState.workspaceError.isNullOrBlank()) {
          TextButton(onClick = onDismissError) {
            Text("Dismiss", style = MaterialTheme.typography.labelMedium, maxLines = 1)
          }
        }
      }
    }
  }
}
