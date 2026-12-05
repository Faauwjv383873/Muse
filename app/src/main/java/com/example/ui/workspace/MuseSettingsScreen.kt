package com.example.ui.workspace

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.FrontHand
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.network.workspace.VmConnectionPhase
import com.example.network.workspace.VoiceCallPhase
import com.example.ui.AuthUiState
import com.example.ui.theme.LocalMuseExtendedColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MuseSettingsScreen(
  authState: AuthUiState,
  workspaceState: MuseWorkspaceUiState,
  onBackToChat: () -> Unit,
  onRefreshOverview: () -> Unit,
  onReconnectVm: () -> Unit,
  onOpenSessionInspector: () -> Unit,
  onOpenApiInspector: () -> Unit,
  onOpenRedeemDialog: () -> Unit,
  onRevealInviteCode: () -> Unit,
  onAppearanceModeChange: (Int) -> Unit,
  onStartVoiceCall: () -> Unit,
  onOpenAutoRefer: () -> Unit = {},
  onSignOut: () -> Unit,
) {
  val context = LocalContext.current
  val extended = LocalMuseExtendedColors.current
  val overview = workspaceState.overview
  var showConnectors by rememberSaveable { mutableStateOf(false) }
  var showChannels by rememberSaveable { mutableStateOf(false) }
  var showWalletDetails by rememberSaveable { mutableStateOf(false) }

  val selectedAppearanceMode = workspaceState.appearanceMode
  val tokenUsage = overview.tokenUsage
  val micPermissionGranted =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
      PackageManager.PERMISSION_GRANTED

  val planDisplayName =
    tokenUsage?.subscriptionType?.takeIf { it.isNotBlank() }?.let { raw ->
      "${raw.lowercase().replaceFirstChar { it.uppercase() }} plan"
    }
      ?: overview.planName.takeIf { it.isNotBlank() }
      ?: if (workspaceState.isLoadingOverview) "Loading plan…" else "Plan unavailable"

  Column(
    modifier =
      Modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Top Navigation: (<) General
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(48.dp),
          ) {
            IconButton(
              onClick = onBackToChat,
              modifier = Modifier.testTag("settings_back_button"),
            ) {
              Icon(Icons.Rounded.ChevronLeft, contentDescription = "Back to chat")
            }
          }
          Text(
            text = "General",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
        IconButton(
          onClick = onRefreshOverview,
          modifier = Modifier.testTag("settings_refresh_button"),
        ) {
          if (workspaceState.isLoadingOverview) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh settings")
          }
        }
      }

      // SECTION: USAGE (Real server data from Server Action 406cd44441421b58cea8309747129141947de9f499)
      Text(
        text = "Usage",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp),
      )

      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = planDisplayName,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
              )
              if (tokenUsage != null) {
                Text(
                  text = "${tokenUsage.percentUsed}% used",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            val statusSubtitle = tokenUsage?.statusSubtitle?.takeIf { it.isNotBlank() }
            if (statusSubtitle != null) {
              Text(
                text = statusSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
              )
            }
            LinearProgressIndicator(
              progress = { ((tokenUsage?.percentUsed ?: 0) / 100f).coerceIn(0f, 1f) },
              modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
              color = MaterialTheme.colorScheme.primary,
              trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
          }

          val activeBonusUsage =
            tokenUsage?.takeIf {
              it.topupTotal > 0L || it.topupBalance > 0L || it.topupRowValueLabel.isNotBlank()
            }
          if (activeBonusUsage != null) {
            val topupUsedRatio =
              if (activeBonusUsage.topupTotal > 0L) {
                ((activeBonusUsage.topupTotal - activeBonusUsage.topupBalance).toFloat() /
                  activeBonusUsage.topupTotal.toFloat()).coerceIn(0f, 1f)
              } else {
                0f
              }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = activeBonusUsage.topupRowLabel.ifBlank { "Additional tokens" },
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                  color = MaterialTheme.colorScheme.onSurface,
                )
                if (activeBonusUsage.topupRowValueLabel.isNotBlank()) {
                  Text(
                    text = activeBonusUsage.topupRowValueLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              Text(
                text = "Never expires",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
              )
              LinearProgressIndicator(
                progress = { topupUsedRatio },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
              )
            }
          } else {
            Text(
              text = "Redeem referral code",
              style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.primary,
              modifier =
                Modifier
                  .clickable(onClick = onOpenRedeemDialog)
                  .padding(top = 2.dp)
                  .testTag("usage_redeem_link"),
            )
          }
        }
      }

      // SECTION: APPEARANCE (Actually drives MuseAuthTheme light/dark/system mode)
      Text(
        text = "Appearance",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp),
      )

      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(18.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column {
            Text(
              text = "Mode",
              style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text =
                when (selectedAppearanceMode) {
                  0 -> "Light"
                  1 -> "Dark"
                  else -> "System"
                },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.padding(vertical = 2.dp),
          ) {
            Row(
              modifier = Modifier.padding(4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              AppearanceModePillButton(
                selected = selectedAppearanceMode == 0,
                icon = Icons.Rounded.LightMode,
                contentDescription = "Light mode",
                testTag = "appearance_light_button",
                onClick = { onAppearanceModeChange(0) },
              )
              AppearanceModePillButton(
                selected = selectedAppearanceMode == 1,
                icon = Icons.Rounded.DarkMode,
                contentDescription = "Dark mode",
                testTag = "appearance_dark_button",
                onClick = { onAppearanceModeChange(1) },
              )
              AppearanceModePillButton(
                selected = selectedAppearanceMode == 2,
                icon = Icons.Rounded.SmartDisplay,
                contentDescription = "System mode",
                testTag = "appearance_system_button",
                onClick = { onAppearanceModeChange(2) },
              )
            }
          }
        }
      }

      // SECTION: CONNECTED WORKSPACE CAPABILITIES
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column {
          SettingsNavRow(
            icon = Icons.Rounded.Extension,
            title = "Connectors",
            subtitle = "${overview.connectors.count { it.state == "connected" }} connected",
            onClick = { showConnectors = !showConnectors },
          )
          AnimatedVisibility(visible = showConnectors) {
            Column(
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              if (overview.connectors.isEmpty()) {
                Text(
                  text = "No connectors returned by VM yet.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              } else {
                overview.connectors.take(12).forEach { c ->
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      c.name,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      c.state,
                      style = MaterialTheme.typography.labelSmall,
                      color =
                        if (c.state == "connected") extended.httpSuccess
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

          SettingsNavRow(
            icon = Icons.Rounded.AccountBalanceWallet,
            title = "Wallet",
            subtitle =
              listOfNotNull(
                overview.creditsDisplay.takeIf { it.isNotBlank() },
                if (!workspaceState.stripePublishableKey.isNullOrBlank()) "Stripe ready" else null,
              ).joinToString(" • ").ifBlank { planDisplayName },
            onClick = { showWalletDetails = !showWalletDetails },
          )
          AnimatedVisibility(visible = showWalletDetails) {
            Column(
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = "Plan: $planDisplayName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              if (overview.creditsDisplay.isNotBlank()) {
                Text(
                  text = "Balance: ${overview.creditsDisplay}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Text(
                text =
                  if (!workspaceState.stripePublishableKey.isNullOrBlank()) {
                    "Stripe Checkout: Configured"
                  } else {
                    "Stripe Checkout: Not initialized"
                  },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

          SettingsNavRow(
            icon = Icons.Rounded.FrontHand,
            title = "Permissions",
            subtitle =
              if (micPermissionGranted) "Microphone granted"
              else "Microphone not granted (tap to open Android settings)",
            onClick = {
              val intent =
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                  data = Uri.fromParts("package", context.packageName, null)
                  addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
              context.startActivity(intent)
            },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

          SettingsNavRow(
            icon = Icons.Rounded.Forum,
            title = "Messaging channels",
            subtitle = "${overview.channels.count { it.connected }} active",
            onClick = { showChannels = !showChannels },
          )
          AnimatedVisibility(visible = showChannels) {
            Column(
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              if (overview.channels.isEmpty()) {
                Text(
                  text = "No channels returned by VM.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              } else {
                overview.channels.forEach { ch ->
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      ch.name,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = if (ch.connected) ch.detail.ifBlank { "connected" } else "inactive",
                      style = MaterialTheme.typography.labelSmall,
                      color =
                        if (ch.connected) extended.httpSuccess
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

          SettingsNavRow(
            icon = Icons.Rounded.Call,
            title = "Voice and Avatar",
            subtitle =
              when {
                workspaceState.voiceCall.phase == VoiceCallPhase.ACTIVE ->
                  "Live call active (${overview.agentName.ifBlank { "Muse" }})"
                workspaceState.voiceCall.avatarPresentationEnabled ->
                  "${overview.agentName.ifBlank { "Muse" }} avatar enabled • Tap to call"
                else -> "Avatar presentation disabled • Tap to call"
              },
            onClick = onStartVoiceCall,
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

          SettingsNavRow(
            icon = Icons.Rounded.SmartToy,
            title = "Default assistant",
            subtitle =
              listOfNotNull(
                overview.agentName.takeIf { it.isNotBlank() },
                overview.activeModel.takeIf { it.isNotBlank() },
              ).joinToString(" • ").ifBlank { "Awaiting VM identity" },
            onClick = onOpenSessionInspector,
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

          SettingsNavRow(
            icon = Icons.Rounded.VerifiedUser,
            title = "Session & Cookies Inspector",
            subtitle = authState.email.ifBlank { "View Meta OIDC & auth check" },
            onClick = onOpenSessionInspector,
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

          SettingsNavRow(
            icon = Icons.Rounded.Http,
            title = "Live HTTP / Noise Inspector",
            subtitle = "Inspect real network traffic",
            onClick = onOpenApiInspector,
          )
        }
      }

      // Referral card: redeem a friend's code + reveal & share your own referral code
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column {
          SettingsNavRow(
            icon = Icons.Rounded.CardGiftcard,
            title = "Redeem referral code",
            subtitle =
              if (overview.inviteInfo?.hasRedeemedInviteCode == true ||
                (tokenUsage?.topupBalance ?: 0L) > 0L
              ) {
                tokenUsage?.topupRowValueLabel?.ifBlank { null } ?: "Bonus tokens active"
              } else {
                overview.inviteInfo?.title?.ifBlank { null } ?: "Redeem an invite code"
              },
            iconTint = MaterialTheme.colorScheme.primary,
            onClick = onOpenRedeemDialog,
          )
          val myInvite = overview.inviteInfo
          if (myInvite != null && (myInvite.inviteState.isNotBlank() || myInvite.code.isNotBlank())) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            Column(
              modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "Your referral code",
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                  color = MaterialTheme.colorScheme.onSurface,
                )
                if (myInvite.maxUses > 0) {
                  Text(
                    text = "${myInvite.usesRemaining}/${myInvite.maxUses} uses left",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }

              if (myInvite.isRevealed && myInvite.code.isNotBlank()) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                  ) {
                    Text(
                      text = myInvite.code,
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.Bold,
                      color = MaterialTheme.colorScheme.onPrimaryContainer,
                      modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                  }
                  OutlinedButton(
                    onClick = {
                      val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                      cm.setPrimaryClip(ClipData.newPlainText("Referral Code", myInvite.code))
                      Toast.makeText(context, "Copied code ${myInvite.code}", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("copy_invite_code_button"),
                  ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy Code")
                  }
                  OutlinedButton(
                    onClick = {
                      val link =
                        if (myInvite.inviteLink.contains(myInvite.code)) myInvite.inviteLink
                        else "${myInvite.inviteLink}?code=${myInvite.code}"
                      val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                      cm.setPrimaryClip(ClipData.newPlainText("Invite Link", link))
                      Toast.makeText(context, "Copied invite link", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("copy_invite_link_button"),
                  ) {
                    Text("Link")
                  }
                }
              } else {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = "••••••",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Button(
                    onClick = onRevealInviteCode,
                    enabled = !workspaceState.isRevealingInviteCode,
                    modifier = Modifier.testTag("reveal_invite_code_button"),
                  ) {
                    if (workspaceState.isRevealingInviteCode) {
                      CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                      )
                      Spacer(Modifier.width(6.dp))
                    }
                    Text("Reveal Code")
                  }
                }
              }

              FilledTonalButton(
                onClick = onOpenAutoRefer,
                modifier = Modifier.fillMaxWidth().testTag("settings_open_auto_refer_button"),
                shape = RoundedCornerShape(12.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.CardGiftcard,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("অটো রেফার টুল খুলুন (Open Auto Refer)")
              }
            }
          }
        }
      }

      // SECTION: SYSTEM, LOGS & DIAGNOSTIC EXPORT
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Rounded.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Text(
                text = "Personal VM & Noise Tunnel",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            Surface(
              shape = CircleShape,
              color =
                if (workspaceState.vmPhase == VmConnectionPhase.CONNECTED) extended.httpSuccess.copy(alpha = 0.15f)
                else MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
            ) {
              Text(
                text = workspaceState.vmPhase.name,
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (workspaceState.vmPhase == VmConnectionPhase.CONNECTED) extended.httpSuccess
                  else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
              )
            }
          }

          Text(
            text = "VM ID: ${overview.vmId.ifBlank { "Unassigned" }}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val fullReport =
                  buildString {
                    appendLine("==================================================")
                    appendLine("MUSE FULL DIAGNOSTIC REPORT (COMPLETE AUDIT LOG)")
                    appendLine("Generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
                    appendLine("==================================================")
                    appendLine("ACCOUNT & SESSION:")
                    appendLine("  Email: ${authState.email}")
                    appendLine("  User: ${overview.userDisplayName} (${overview.userHandle})")
                    appendLine("  Active Model: ${overview.activeModel}")
                    appendLine("  Plan: $planDisplayName • Credits: ${overview.creditsDisplay}")
                    appendLine("  Token Usage: ${tokenUsage?.topupRowValueLabel.orEmpty()}")
                    appendLine()
                    appendLine("VM & PROTOCOL TUNNEL:")
                    appendLine("  VM ID: ${overview.vmId}")
                    appendLine("  VM Phase: ${workspaceState.vmPhase}")
                    appendLine("  VM Health: ${overview.vmHealth}")
                    appendLine("  VM Status Msg: ${workspaceState.vmStatusMessage}")
                    appendLine("  Last Error: ${workspaceState.workspaceError ?: "None"}")
                    appendLine()
                    appendLine("WORKSPACE TRANSCRIPT:")
                    appendLine("  Active Chat: ${workspaceState.activeSessionTitle} (${workspaceState.activeSessionId ?: "main"})")
                    appendLine("  Messages Loaded: ${workspaceState.messages.size}")
                    workspaceState.messages.takeLast(10).forEach { m ->
                      appendLine("  [seq ${m.seq}] ${if (m.isUser) "USER" else "MUSE"}: ${m.text.take(80)}${if (m.imageUrl != null) " [IMG: ${m.imageUrl}]" else ""}")
                    }
                  }
                cm.setPrimaryClip(ClipData.newPlainText("Muse Full Diagnostics", fullReport))
                Toast.makeText(context, "Full diagnostic log copied to clipboard!", Toast.LENGTH_LONG).show()
              },
              modifier = Modifier.weight(1f).testTag("copy_full_diagnostic_log_button"),
            ) {
              Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Copy Full Diagnostics")
            }
            OutlinedButton(
              onClick = onReconnectVm,
              modifier = Modifier.testTag("settings_reconnect_vm_button"),
            ) {
              Text("Reconnect")
            }
          }
        }
      }

      // Sign out button
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
      ) {
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .clickable(onClick = onSignOut)
              .padding(16.dp)
              .testTag("settings_sign_out_button"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Logout,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = "Sign out",
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    }
  }
}

@Composable
fun RedeemReferralCodeDialog(
  workspaceState: MuseWorkspaceUiState,
  onCloseRedeemDialog: () -> Unit,
  onRedeemCode: (String) -> Unit,
  onRevealInviteCode: () -> Unit,
) {
  val context = LocalContext.current
  val extended = LocalMuseExtendedColors.current
  val overview = workspaceState.overview
  var codeInput by rememberSaveable { mutableStateOf("") }
  val isRedeemed =
    overview.inviteInfo?.hasRedeemedInviteCode == true ||
      workspaceState.redeemResult?.success == true ||
      (overview.tokenUsage?.topupBalance ?: 0L) > 0L

  AlertDialog(
    onDismissRequest = onCloseRedeemDialog,
    icon = {
      Icon(
        imageVector = Icons.Rounded.CardGiftcard,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(28.dp),
      )
    },
    title = {
      Text("Redeem referral code", style = MaterialTheme.typography.titleLarge)
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (isRedeemed) {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = extended.httpSuccess.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, extended.httpSuccess.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = "Referral Code Redeemed",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = extended.httpSuccess,
              )
              val bonusLabel = overview.tokenUsage?.topupRowValueLabel?.takeIf { it.isNotBlank() }
              if (bonusLabel != null) {
                Text(
                  text = bonusLabel,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
              Text(
                text = "Your bonus usage never expires.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        } else {
          val subtitle = overview.inviteInfo?.subtitle?.takeIf { it.isNotBlank() }
          if (subtitle != null) {
            Text(
              text = subtitle,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            Text(
              text = "Enter an invite code to activate your Muse workspace and bonus tokens.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          OutlinedTextField(
            value = codeInput,
            onValueChange = { codeInput = it.uppercase().take(12) },
            label = { Text("Referral code") },
            placeholder = { Text("Enter invite code") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("referral_code_input"),
            enabled = !workspaceState.isRedeemingCode,
          )
          if (workspaceState.redeemResult != null && !workspaceState.redeemResult.success) {
            Text(
              text = workspaceState.redeemResult.errorMessage ?: "Redemption failed",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }

        val myInvite = overview.inviteInfo
        if (myInvite != null && (myInvite.inviteState.isNotBlank() || myInvite.code.isNotBlank())) {
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text =
                if (myInvite.maxUses > 0) {
                  "Your referral code (${myInvite.usesRemaining}/${myInvite.maxUses} uses left)"
                } else {
                  "Your referral code"
                },
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
            )
            if (myInvite.isRevealed && myInvite.code.isNotBlank()) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                  Text(
                    text = myInvite.code,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                  )
                }
                OutlinedButton(
                  onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Referral Code", myInvite.code))
                    Toast.makeText(context, "Copied code ${myInvite.code}", Toast.LENGTH_SHORT).show()
                  },
                  modifier = Modifier.testTag("dialog_copy_invite_code_button"),
                ) {
                  Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Copy")
                }
              }
            } else {
              OutlinedButton(
                onClick = onRevealInviteCode,
                enabled = !workspaceState.isRevealingInviteCode,
                modifier = Modifier.testTag("dialog_reveal_invite_code_button"),
              ) {
                if (workspaceState.isRevealingInviteCode) {
                  CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                  Spacer(Modifier.width(6.dp))
                }
                Text("Reveal my referral code")
              }
            }
          }
        }
      }
    },
    confirmButton = {
      if (!isRedeemed) {
        Button(
          onClick = { onRedeemCode(codeInput) },
          enabled = codeInput.isNotBlank() && !workspaceState.isRedeemingCode,
          modifier = Modifier.testTag("submit_referral_code_button"),
        ) {
          if (workspaceState.isRedeemingCode) {
            CircularProgressIndicator(
              modifier = Modifier.size(16.dp),
              strokeWidth = 2.dp,
              color = MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(Modifier.width(8.dp))
          }
          Text("Redeem")
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onCloseRedeemDialog) {
        Text(if (isRedeemed) "Done" else "Cancel")
      }
    },
  )
}

@Composable
private fun AppearanceModePillButton(
  selected: Boolean,
  icon: ImageVector,
  contentDescription: String,
  testTag: String,
  onClick: () -> Unit,
) {
  Surface(
    shape = CircleShape,
    color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
    shadowElevation = if (selected) 1.dp else 0.dp,
    modifier = Modifier.size(40.dp).clickable(onClick = onClick).testTag(testTag),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = Modifier.size(18.dp),
        tint = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
private fun SettingsNavRow(
  icon: ImageVector,
  title: String,
  subtitle: String? = null,
  iconTint: Color = MaterialTheme.colorScheme.onSurface,
  onClick: () -> Unit,
) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = iconTint,
        modifier = Modifier.size(22.dp),
      )
      Column {
        Text(
          text = title,
          style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
          color = MaterialTheme.colorScheme.onSurface,
        )
        if (!subtitle.isNullOrBlank()) {
          Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
    Icon(
      imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
    )
  }
}
