package com.example.ui.tempmail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.webkit.WebSettings
import android.webkit.WebView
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.network.tempmail.TempMailAccount
import com.example.network.tempmail.TempMailCryptoAndOtp
import com.example.network.tempmail.TempMailMessage
import com.example.network.tempmail.TempMailProviderType
import com.example.ui.theme.LocalMuseExtendedColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TempMailScreen(
  uiState: TempMailUiState,
  isCurrentDestination: Boolean = true,
  onSetScreenActive: (Boolean) -> Unit,
  onToggleAutoPolling: (Boolean) -> Unit,
  onRefreshNow: () -> Unit,
  onOpenCreateModal: () -> Unit,
  onCloseCreateModal: () -> Unit,
  onCreateRandom: () -> Unit,
  onCreateDomain: (String, String) -> Unit,
  onCreatePopular: (String, Boolean) -> Unit,
  onRefreshDomains: () -> Unit,
  onOpenSwitchModal: () -> Unit,
  onCloseSwitchModal: () -> Unit,
  onSetSwitchFilter: (TempMailProviderType?) -> Unit,
  onSwitchAccount: (String) -> Unit,
  onDeleteAccount: (String) -> Unit,
  onOpenMessage: (TempMailMessage) -> Unit,
  onCloseMessage: () -> Unit,
  onDismissError: () -> Unit,
  onClearSnack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val extended = LocalMuseExtendedColors.current

  DisposableEffect(lifecycleOwner, isCurrentDestination) {
    val observer =
      LifecycleEventObserver { _, event ->
        when (event) {
          Lifecycle.Event.ON_RESUME -> onSetScreenActive(isCurrentDestination)
          Lifecycle.Event.ON_PAUSE -> onSetScreenActive(false)
          else -> Unit
        }
      }
    lifecycleOwner.lifecycle.addObserver(observer)
    val isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    onSetScreenActive(isCurrentDestination && isResumed)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      onSetScreenActive(false)
    }
  }

  LaunchedEffect(uiState.snackMessage) {
    val msg = uiState.snackMessage
    if (!msg.isNullOrBlank()) {
      Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
      onClearSnack()
    }
  }

  if (uiState.showCreateModal) {
    CreateTempMailDialog(
      uiState = uiState,
      onDismiss = onCloseCreateModal,
      onCreateRandom = onCreateRandom,
      onCreateDomain = onCreateDomain,
      onCreatePopular = onCreatePopular,
      onRefreshDomains = onRefreshDomains,
    )
  }

  if (uiState.showSwitchModal) {
    SwitchEmailDialog(
      uiState = uiState,
      onDismiss = onCloseSwitchModal,
      onSelectFilter = onSetSwitchFilter,
      onSelectAccount = onSwitchAccount,
      onDeleteAccount = onDeleteAccount,
    )
  }

  val selectedMessage = uiState.selectedMessage
  if (selectedMessage != null) {
    TempMailMessageDetailDialog(
      message = selectedMessage,
      isLoadingFullBody = uiState.isLoadingFullBody,
      onDismiss = onCloseMessage,
      onCopyOtp = { otp -> copyToClipboard(context, "OTP Code", otp, "OTP $otp copied") },
    )
  }

  Column(modifier = modifier.fillMaxSize()) {
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        // Active Email Address Card
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.AlternateEmail,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(20.dp),
                )
                Text(
                  text = "Temp Mail & OTP Receiver",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }

              val activeAcc = uiState.activeAccount
              if (activeAcc != null) {
                ProviderBadge(provider = activeAcc.provider)
              }
            }

            val active = uiState.activeAccount
            if (active != null) {
              Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    SelectionContainer {
                      Text(
                        text = active.email,
                        style = MaterialTheme.typography.bodyLarge.copy(
                          fontFamily = FontFamily.Monospace,
                          fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                    val subtitle =
                      when (active.provider) {
                        TempMailProviderType.RANDOM -> "2-day expiry • mob2.temp-mail.org"
                        TempMailProviderType.POPULAR -> "Gmail dot-trick • 1timetech.com"
                        TempMailProviderType.DOMAIN -> "Custom domain • temp-mail.io"
                      }
                    Text(
                      text = subtitle,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }

                  IconButton(
                    onClick = { copyToClipboard(context, "Email Address", active.email, "Email copied") },
                    modifier = Modifier.testTag("tempmail_copy_email_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.ContentCopy,
                      contentDescription = "Copy active email",
                      tint = MaterialTheme.colorScheme.primary,
                    )
                  }
                }
              }

              val latestOtp = uiState.latestOtp
              if (latestOtp != null) {
                Surface(
                  shape = MaterialTheme.shapes.medium,
                  color = extended.httpSuccess.copy(alpha = 0.12f),
                  border = BorderStroke(1.dp, extended.httpSuccess.copy(alpha = 0.45f)),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                      modifier = Modifier.weight(1f),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = extended.httpSuccess,
                        modifier = Modifier.size(18.dp),
                      )
                      Column {
                        Text(
                          text = "Latest OTP Detected",
                          style = MaterialTheme.typography.labelSmall,
                          color = extended.httpSuccess,
                        )
                        Text(
                          text = latestOtp,
                          style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                          ),
                          color = MaterialTheme.colorScheme.onSurface,
                        )
                      }
                    }
                    FilledTonalButton(
                      onClick = { copyToClipboard(context, "OTP Code", latestOtp, "OTP $latestOtp copied") },
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                      Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Copy OTP", maxLines = 1)
                    }
                  }
                }
              }
            } else {
              Text(
                text = "No active temporary email yet. Create a Random, Custom Domain, or Gmail dot-trick mailbox below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = onOpenCreateModal,
                modifier = Modifier.testTag("tempmail_new_email_button"),
              ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Get a New Email", maxLines = 1)
              }

              OutlinedButton(
                onClick = onOpenSwitchModal,
                enabled = uiState.accounts.isNotEmpty(),
                modifier = Modifier.testTag("tempmail_switch_button"),
              ) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Switch (${uiState.accounts.size})", maxLines = 1)
              }

              OutlinedButton(
                onClick = { onToggleAutoPolling(!uiState.isAutoPollingEnabled) },
              ) {
                Icon(
                  imageVector = if (uiState.isAutoPollingEnabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(if (uiState.isAutoPollingEnabled) "5s Poll: On" else "5s Poll: Off", maxLines = 1)
              }
            }
          }
        }
      }

      if (!uiState.errorMessage.isNullOrBlank()) {
        item {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = uiState.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
              )
              TextButton(onClick = onDismissError) {
                Text("Dismiss")
              }
            }
          }
        }
      }

      // Inbox Header
      item {
        Row(
          modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "Inbox",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurface,
            )
            if (uiState.activeMessages.isNotEmpty()) {
              Badge(
                containerColor =
                  if (uiState.unreadCount > 0) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor =
                  if (uiState.unreadCount > 0) MaterialTheme.colorScheme.onPrimary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              ) {
                Text(
                  if (uiState.unreadCount > 0) "${uiState.unreadCount} new / ${uiState.activeMessages.size}"
                  else "${uiState.activeMessages.size}"
                )
              }
            }
            if (uiState.isPollingNow) {
              CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            if (uiState.lastUpdatedMs > 0L) {
              Text(
                text = formatRelativeTime(uiState.lastUpdatedMs / 1000L),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            IconButton(
              onClick = onRefreshNow,
              enabled = uiState.activeAccount != null && !uiState.isPollingNow,
              modifier = Modifier.testTag("tempmail_refresh_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = "Refresh inbox",
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }

      if (uiState.activeMessages.isEmpty()) {
        item {
          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(28.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Email,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(36.dp),
              )
              Text(
                text =
                  if (uiState.activeAccount == null) "Create an email address to receive messages"
                  else "Waiting for incoming emails…",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Auto-checking every 5 seconds with ETag / 304 caching. Verification codes will appear automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      } else {
        items(uiState.activeMessages, key = { it.id }) { msg ->
          InboxMessageCard(
            msg = msg,
            onClick = { onOpenMessage(msg) },
            onCopyOtp = { otp -> copyToClipboard(context, "OTP Code", otp, "OTP $otp copied") },
          )
        }
      }
    }
  }
}

@Composable
private fun InboxMessageCard(
  msg: TempMailMessage,
  onClick: () -> Unit,
  onCopyOtp: (String) -> Unit,
) {
  val context = LocalContext.current
  val extended = LocalMuseExtendedColors.current

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border =
      BorderStroke(
        width = 1.dp,
        color =
          if (!msg.isRead) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
          else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
      ),
    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
          modifier = Modifier.size(40.dp),
        ) {
          SubcomposeAsyncImage(
            model =
              ImageRequest.Builder(context)
                .data(TempMailCryptoAndOtp.gravatarUrl(msg.fromEmail))
                .crossfade(true)
                .build(),
            contentDescription = msg.fromName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().clip(CircleShape),
            error = {
              Box(contentAlignment = Alignment.Center) {
                Text(
                  text = msg.fromName.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
              }
            },
          )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              modifier = Modifier.weight(1f),
            ) {
              if (!msg.isRead) {
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(7.dp),
                ) {}
              }
              Text(
                text = msg.fromName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (!msg.isRead) FontWeight.Bold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Text(
              text = formatRelativeTime(msg.receivedAtEpochSec),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          Text(
            text = msg.subject,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      if (msg.bodyPreview.isNotBlank()) {
        Text(
          text = msg.bodyPreview,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        if (msg.attachmentsCount > 0) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.AttachFile,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = "${msg.attachmentsCount} attachment(s)",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        } else {
          Spacer(Modifier.width(1.dp))
        }

        if (!msg.extractedOtp.isNullOrBlank()) {
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = extended.httpSuccess.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, extended.httpSuccess.copy(alpha = 0.5f)),
            modifier = Modifier.clickable { onCopyOtp(msg.extractedOtp) },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = null,
                tint = extended.httpSuccess,
                modifier = Modifier.size(13.dp),
              )
              Text(
                text = "Copy OTP: ${msg.extractedOtp}",
                style = MaterialTheme.typography.labelMedium.copy(
                  fontFamily = FontFamily.Monospace,
                  fontWeight = FontWeight.Bold,
                ),
                color = extended.httpSuccess,
              )
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun CreateTempMailDialog(
  uiState: TempMailUiState,
  onDismiss: () -> Unit,
  onCreateRandom: () -> Unit,
  onCreateDomain: (String, String) -> Unit,
  onCreatePopular: (String, Boolean) -> Unit,
  onRefreshDomains: () -> Unit,
) {
  var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0: Domain, 1: Random, 2: Popular
  var domainUsername by rememberSaveable { mutableStateOf("") }
  var selectedDomain by rememberSaveable(uiState.domains) {
    mutableStateOf(uiState.domains.firstOrNull()?.name ?: "")
  }
  var popularBaseEmail by rememberSaveable { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Get a New Email Address") },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
          Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Domain") })
          Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Random") })
          Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Popular") })
        }

        when (selectedTab) {
          0 -> {
            OutlinedTextField(
              value = domainUsername,
              onValueChange = { domainUsername = it },
              label = { Text("Custom username") },
              placeholder = { Text("alex.dev") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("tempmail_domain_user_input"),
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "Available Domains (${uiState.domains.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              IconButton(onClick = onRefreshDomains, modifier = Modifier.size(32.dp)) {
                if (uiState.isLoadingDomains) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                  Icon(Icons.Rounded.Refresh, contentDescription = "Reload domains", modifier = Modifier.size(18.dp))
                }
              }
            }

            if (uiState.domains.isEmpty()) {
              Text(
                text = if (uiState.isLoadingDomains) "Loading domains from api.internal.temp-mail.io…" else "Tap refresh above to fetch public domains.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                uiState.domains.take(16).forEach { dom ->
                  FilterChip(
                    selected = selectedDomain == dom.name,
                    onClick = { selectedDomain = dom.name },
                    label = { Text("@${dom.name}") },
                  )
                }
              }
            }

            Button(
              onClick = { onCreateDomain(domainUsername, selectedDomain) },
              enabled = !uiState.isCreatingEmail && domainUsername.isNotBlank() && selectedDomain.isNotBlank(),
              modifier = Modifier.fillMaxWidth(),
            ) {
              if (uiState.isCreatingEmail) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(8.dp))
              }
              Text("Create ${domainUsername.ifBlank { "user" }}@${selectedDomain.ifBlank { "domain" }}")
            }
          }

          1 -> {
            Text(
              text = "Generates an instant disposable email via mob2.temp-mail.org with JWT inbox authentication.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "Notice: Random addresses expire automatically after 2 days.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(10.dp),
              )
            }
            Button(
              onClick = onCreateRandom,
              enabled = !uiState.isCreatingEmail,
              modifier = Modifier.fillMaxWidth().testTag("tempmail_create_random_button"),
            ) {
              if (uiState.isCreatingEmail) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(8.dp))
              }
              Text("Generate Random Email")
            }
          }

          2 -> {
            Text(
              text = "Long-term & restorable Virtual Gmail dot-trick addresses polled via mail-server-2.1timetech.com.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
              value = popularBaseEmail,
              onValueChange = { popularBaseEmail = it },
              label = { Text("Base Gmail or dotted address") },
              placeholder = { Text("example@gmail.com") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("tempmail_popular_input"),
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = { onCreatePopular(popularBaseEmail, false) },
                enabled = popularBaseEmail.isNotBlank(),
                modifier = Modifier.weight(1f),
              ) {
                Text("Use Exact", maxLines = 1)
              }
              Button(
                onClick = { onCreatePopular(popularBaseEmail, true) },
                enabled = popularBaseEmail.isNotBlank(),
                modifier = Modifier.weight(1f),
              ) {
                Text("Dot-Trick", maxLines = 1)
              }
            }
          }
        }
      }
    },
    confirmButton = {},
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Close")
      }
    },
  )
}

@Composable
private fun SwitchEmailDialog(
  uiState: TempMailUiState,
  onDismiss: () -> Unit,
  onSelectFilter: (TempMailProviderType?) -> Unit,
  onSelectAccount: (String) -> Unit,
  onDeleteAccount: (String) -> Unit,
) {
  val filtered =
    remember(uiState.accounts, uiState.switchFilter) {
      val f = uiState.switchFilter
      if (f == null) uiState.accounts else uiState.accounts.filter { it.provider == f }
    }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Switch Email Address") },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          FilterChip(
            selected = uiState.switchFilter == null,
            onClick = { onSelectFilter(null) },
            label = { Text("All (${uiState.accounts.size})") },
          )
          TempMailProviderType.entries.forEach { p ->
            FilterChip(
              selected = uiState.switchFilter == p,
              onClick = { onSelectFilter(if (uiState.switchFilter == p) null else p) },
              label = { Text(p.badgeLabel) },
            )
          }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          items(filtered, key = { it.email }) { acc ->
            SwitchAccountRow(
              account = acc,
              isSelected = acc.email.equals(uiState.activeEmail, ignoreCase = true),
              onSelect = { onSelectAccount(acc.email) },
              onDelete = { onDeleteAccount(acc.email) },
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text("Done")
      }
    },
  )
}

@Composable
private fun SwitchAccountRow(
  account: TempMailAccount,
  isSelected: Boolean,
  onSelect: () -> Unit,
  onDelete: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color =
      if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
      else MaterialTheme.colorScheme.surfaceContainerLow,
    modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.weight(1f),
      ) {
        RadioButton(selected = isSelected, onClick = onSelect)
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = account.email,
            style = MaterialTheme.typography.bodySmall.copy(
              fontFamily = FontFamily.Monospace,
              fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${account.provider.badgeLabel} • ${account.messages.size} msg • ${formatRelativeTime(account.createdAtMs / 1000L)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
        Icon(
          imageVector = Icons.Rounded.DeleteOutline,
          contentDescription = "Delete mailbox",
          tint = MaterialTheme.colorScheme.error,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

@Composable
private fun TempMailMessageDetailDialog(
  message: TempMailMessage,
  isLoadingFullBody: Boolean,
  onDismiss: () -> Unit,
  onCopyOtp: (String) -> Unit,
) {
  val extended = LocalMuseExtendedColors.current

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = message.subject,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text =
            if (message.fromEmail.isNotBlank()) "${message.fromName} <${message.fromEmail}>"
            else message.fromName,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().heightIn(max = 430.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (!message.extractedOtp.isNullOrBlank()) {
          Surface(
            shape = MaterialTheme.shapes.small,
            color = extended.httpSuccess.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, extended.httpSuccess.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = extended.httpSuccess, modifier = Modifier.size(16.dp))
                Text(
                  text = "OTP: ${message.extractedOtp}",
                  style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                  ),
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
              TextButton(onClick = { onCopyOtp(message.extractedOtp) }) {
                Text("Copy OTP")
              }
            }
          }
        }

        if (isLoadingFullBody) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Text("Fetching full email body…", style = MaterialTheme.typography.bodySmall)
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        if (message.bodyHtml.isNotBlank()) {
          val safeHtml = remember(message.bodyHtml) { sanitizeHtmlForDisplay(message.bodyHtml) }
          AndroidView(
            factory = { ctx ->
              WebView(ctx).apply {
                settings.apply {
                  javaScriptEnabled = false
                  allowFileAccess = false
                  allowContentAccess = false
                  builtInZoomControls = false
                  displayZoomControls = false
                  cacheMode = WebSettings.LOAD_NO_CACHE
                }
                setBackgroundColor(android.graphics.Color.WHITE)
              }
            },
            update = { webView ->
              webView.loadDataWithBaseURL(null, safeHtml, "text/html", "UTF-8", null)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 300.dp).clip(MaterialTheme.shapes.small),
          )
        } else {
          SelectionContainer {
            Text(
              text = message.bodyText.ifBlank { message.bodyPreview }.ifBlank { "(Empty email body)" },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            )
          }
        }
      }
    },
    confirmButton = {
      if (!message.extractedOtp.isNullOrBlank()) {
        Button(onClick = { onCopyOtp(message.extractedOtp) }) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Copy OTP")
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Close")
      }
    },
  )
}

@Composable
private fun ProviderBadge(provider: TempMailProviderType) {
  val containerColor =
    when (provider) {
      TempMailProviderType.RANDOM -> MaterialTheme.colorScheme.secondaryContainer
      TempMailProviderType.POPULAR -> MaterialTheme.colorScheme.primaryContainer
      TempMailProviderType.DOMAIN -> MaterialTheme.colorScheme.tertiaryContainer
    }
  val textColor =
    when (provider) {
      TempMailProviderType.RANDOM -> MaterialTheme.colorScheme.onSecondaryContainer
      TempMailProviderType.POPULAR -> MaterialTheme.colorScheme.onPrimaryContainer
      TempMailProviderType.DOMAIN -> MaterialTheme.colorScheme.onTertiaryContainer
    }
  Surface(shape = RoundedCornerShape(999.dp), color = containerColor) {
    Text(
      text = provider.badgeLabel,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.SemiBold,
      color = textColor,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
    )
  }
}

private fun sanitizeHtmlForDisplay(rawHtml: String): String {
  val noScripts =
    rawHtml
      .replace(Regex("""<script[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""on[a-z]+\s*=\s*["'][^"']*["']""", RegexOption.IGNORE_CASE), "")
  return """
    <!DOCTYPE html>
    <html>
      <head>
        <meta name="viewport" content="width=device-width, initial-scale=1.0" />
        <style>
          body { font-family: sans-serif; font-size: 14px; line-height: 1.45; color: #111827; padding: 8px; margin: 0; word-wrap: break-word; }
          img { max-width: 100%; height: auto; }
          pre, code { white-space: pre-wrap; word-break: break-word; }
        </style>
      </head>
      <body>$noScripts</body>
    </html>
  """.trimIndent()
}

private fun formatRelativeTime(epochSec: Long): String {
  if (epochSec <= 0L) return "just now"
  val diffSec = (System.currentTimeMillis() / 1000L - epochSec).coerceAtLeast(0L)
  return when {
    diffSec < 10 -> "just now"
    diffSec < 60 -> "${diffSec}s ago"
    diffSec < 3600 -> "${diffSec / 60}m ago"
    diffSec < 86400 -> "${diffSec / 3600}h ago"
    else -> "${diffSec / 86400}d ago"
  }
}

private fun copyToClipboard(context: Context, label: String, value: String, toast: String) {
  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
  cm.setPrimaryClip(ClipData.newPlainText(label, value))
  Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}
