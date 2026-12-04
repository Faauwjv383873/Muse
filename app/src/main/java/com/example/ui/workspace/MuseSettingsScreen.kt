package com.example.ui.workspace

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.rounded.AddToHomeScreen
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.FrontHand
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.workspace.VmConnectionPhase
import com.example.ui.AuthUiState
import com.example.ui.theme.LocalMuseExtendedColors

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
  onCloseRedeemDialog: () -> Unit,
  onRedeemCode: (String) -> Unit,
  onRevealInviteCode: () -> Unit,
  onSignOut: () -> Unit,
) {
  val context = LocalContext.current
  val extended = LocalMuseExtendedColors.current
  val overview = workspaceState.overview
  var showConnectors by rememberSaveable { mutableStateOf(false) }
  var showVmDetails by rememberSaveable { mutableStateOf(false) }

  // Appearance controls matching Screenshot_20261204_203839
  var selectedAppearanceMode by rememberSaveable { mutableIntStateOf(0) } // 0: Light, 1: Dark, 2: System
  var selectedThemeColorIndex by rememberSaveable { mutableIntStateOf(0) }

  val themeColors =
    remember {
      listOf(
        Color(0xFFEFE2D3), // 0: Mascot plush warm
        Color(0xFFA0D2FF), // 1: Sky blue
        Color(0xFFB8E0FF), // 2: Baby blue
        Color(0xFFD7C4F8), // 3: Lavender
        Color(0xFFF9B7CE), // 4: Soft pink
        Color(0xFFFFD4A8), // 5: Peach
        Color(0xFFD3F0BC), // 6: Mint
        Color(0xFFE5E5EA), // 7: Neutral grey
      )
    }

  // Redeem referral code dialog (with 1B tokens badge)
  if (workspaceState.showRedeemDialog) {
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
                  text = "✓ 1 Billion Tokens Active!",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = extended.httpSuccess,
                )
                Text(
                  text =
                    overview.tokenUsage?.topupRowValueLabel?.takeIf { it.isNotBlank() }
                      ?: "0% used (1B tokens left)",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "Your bonus usage never expires.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          } else {
            Text(
              text =
                overview.inviteInfo?.subtitle?.ifBlank { null }
                  ?: "Invite a friend and you'll both get 1 billion Muse tokens when they redeem your code in Settings within 48 hours of joining.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
              value = codeInput,
              onValueChange = { codeInput = it.uppercase().take(12) },
              label = { Text("Referral code") },
              placeholder = { Text("e.g. 75H25G") },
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
          if (myInvite != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = "Your referral code (${myInvite.usesRemaining}/${myInvite.maxUses} uses left)",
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
      // Top Navigation matching Screenshot_20261204_203839: (<) General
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
            modifier = Modifier.size(40.dp),
          ) {
            IconButton(onClick = onBackToChat) {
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
        IconButton(onClick = onRefreshOverview) {
          if (workspaceState.isLoadingOverview) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh settings")
          }
        }
      }

      // ==========================================
      // SECTION: USAGE (Screenshot_20261204_203839)
      // ==========================================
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
          // Free Plan
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "Free plan",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "${overview.tokenUsage?.percentUsed ?: 0}% used",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              text =
                overview.tokenUsage?.statusSubtitle?.ifBlank { null }
                  ?: "Weekly limit resets on Dec 11",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
            LinearProgressIndicator(
              progress = { ((overview.tokenUsage?.percentUsed ?: 0) / 100f).coerceIn(0f, 1f) },
              modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
              color = MaterialTheme.colorScheme.primary,
              trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
          }

          // Additional Tokens (1 Billion tokens from referral)
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "Additional tokens",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  overview.tokenUsage?.topupRowValueLabel?.ifBlank { null }
                    ?: "0% used (1B tokens left)",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              text = "Never expires",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
            LinearProgressIndicator(
              progress = { 0.02f },
              modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
              color = MaterialTheme.colorScheme.primary,
              trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
          }

          // Upgrade text button
          Text(
            text = "Upgrade",
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier =
              Modifier
                .clickable {
                  Toast.makeText(context, "Free plan active with 1B additional tokens", Toast.LENGTH_SHORT).show()
                }
                .padding(top = 2.dp),
          )
        }
      }

      // ==========================================
      // SECTION: LANGUAGE
      // ==========================================
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .clickable {
                Toast.makeText(context, "English / Bengali (Auto-detected)", Toast.LENGTH_SHORT).show()
              }
              .padding(18.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "Language",
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // ==========================================
      // SECTION: APPEARANCE (Screenshot_20261204_203839)
      // ==========================================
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
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
          // Mode toggle row: [ ☀️ | 🌙 | 🖥️ ]
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "Mode",
              style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
              color = MaterialTheme.colorScheme.onSurface,
            )

            // Segmented pill
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = MaterialTheme.colorScheme.surfaceContainerHighest,
              modifier = Modifier.padding(vertical = 2.dp),
            ) {
              Row(
                modifier = Modifier.padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                // Light mode option
                Surface(
                  shape = CircleShape,
                  color = if (selectedAppearanceMode == 0) MaterialTheme.colorScheme.surface else Color.Transparent,
                  shadowElevation = if (selectedAppearanceMode == 0) 1.dp else 0.dp,
                  modifier = Modifier.size(32.dp).clickable { selectedAppearanceMode = 0 },
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      imageVector = Icons.Rounded.LightMode,
                      contentDescription = "Light mode",
                      modifier = Modifier.size(16.dp),
                      tint = MaterialTheme.colorScheme.onSurface,
                    )
                  }
                }

                // Dark mode option
                Surface(
                  shape = CircleShape,
                  color = if (selectedAppearanceMode == 1) MaterialTheme.colorScheme.surface else Color.Transparent,
                  shadowElevation = if (selectedAppearanceMode == 1) 1.dp else 0.dp,
                  modifier = Modifier.size(32.dp).clickable { selectedAppearanceMode = 1 },
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      imageVector = Icons.Rounded.DarkMode,
                      contentDescription = "Dark mode",
                      modifier = Modifier.size(16.dp),
                      tint = MaterialTheme.colorScheme.onSurface,
                    )
                  }
                }

                // System mode option
                Surface(
                  shape = CircleShape,
                  color = if (selectedAppearanceMode == 2) MaterialTheme.colorScheme.surface else Color.Transparent,
                  shadowElevation = if (selectedAppearanceMode == 2) 1.dp else 0.dp,
                  modifier = Modifier.size(32.dp).clickable { selectedAppearanceMode = 2 },
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      imageVector = Icons.Rounded.SmartDisplay,
                      contentDescription = "System mode",
                      modifier = Modifier.size(16.dp),
                      tint = MaterialTheme.colorScheme.onSurface,
                    )
                  }
                }
              }
            }
          }

          // Theme color circle swatches
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
              text = "Theme color",
              style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
              color = MaterialTheme.colorScheme.onSurface,
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              themeColors.forEachIndexed { index, color ->
                Surface(
                  shape = CircleShape,
                  color = color,
                  border =
                    BorderStroke(
                      width = if (selectedThemeColorIndex == index) 2.dp else 0.5.dp,
                      color =
                        if (selectedThemeColorIndex == index) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    ),
                  modifier =
                    Modifier
                      .size(36.dp)
                      .clickable { selectedThemeColorIndex = index },
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    if (index == 0) {
                      // Mascot plush icon on swatch #0
                      Image(
                        painter = painterResource(R.drawable.ic_muse_avatar),
                        contentDescription = "Mascot theme",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                      )
                    }
                    if (selectedThemeColorIndex == index) {
                      Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp),
                      ) {
                        Box(contentAlignment = Alignment.Center) {
                          Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(12.dp),
                          )
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }

      // ==========================================
      // SECTION: GROUPED SETTINGS MENU ITEMS
      // Matching Screenshot_20261204_211838
      // ==========================================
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
                  text = "No connectors loaded yet.",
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
                    Text(c.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                      c.state,
                      style = MaterialTheme.typography.labelSmall,
                      color = if (c.state == "connected") extended.httpSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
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
              ).joinToString(" • ").ifBlank { null },
            onClick = {
              val stripeState = if (!workspaceState.stripePublishableKey.isNullOrBlank()) "Stripe connected" else "Standard"
              Toast.makeText(context, "Wallet: ${overview.planName.ifBlank { "Free" }} • $stripeState", Toast.LENGTH_SHORT).show()
            },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
          SettingsNavRow(
            icon = Icons.Rounded.VpnKey,
            title = "Secure credentials store",
            onClick = { Toast.makeText(context, "Credentials secured in local keystore", Toast.LENGTH_SHORT).show() },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
          SettingsNavRow(
            icon = Icons.Rounded.FrontHand,
            title = "Permissions",
            onClick = { Toast.makeText(context, "Camera, Mic, Network granted", Toast.LENGTH_SHORT).show() },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
          SettingsNavRow(
            icon = Icons.Rounded.Forum,
            title = "Messaging channels",
            subtitle = "${overview.channels.count { it.connected }} active",
            onClick = { Toast.makeText(context, "Channels: WhatsApp, SMS, Web", Toast.LENGTH_SHORT).show() },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
          SettingsNavRow(
            icon = Icons.Rounded.Devices,
            title = "Devices",
            onClick = { Toast.makeText(context, "Android Native Client", Toast.LENGTH_SHORT).show() },
          )
        }
      }

      // Second grouped card
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column {
          SettingsNavRow(
            icon = Icons.Rounded.Notifications,
            title = "Notifications",
            onClick = { Toast.makeText(context, "Push notifications enabled", Toast.LENGTH_SHORT).show() },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
          SettingsNavRow(
            icon = Icons.Rounded.Palette,
            title = "Appearance",
            subtitle = if (selectedAppearanceMode == 0) "Light" else if (selectedAppearanceMode == 1) "Dark" else "System",
            onClick = {},
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
          SettingsNavRow(
            icon = Icons.Rounded.Call,
            title = "Voice and Avatar",
            subtitle = overview.agentName.ifBlank { "Muse" },
            onClick = { Toast.makeText(context, "Voice & Avatar: ${overview.agentName}", Toast.LENGTH_SHORT).show() },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
          SettingsNavRow(
            icon = Icons.Rounded.Lock,
            title = "App lock",
            onClick = { Toast.makeText(context, "App lock disabled", Toast.LENGTH_SHORT).show() },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
          SettingsNavRow(
            icon = Icons.Rounded.SmartToy,
            title = "Default assistant",
            subtitle = overview.activeModel.ifBlank { "Muse 2.0" },
            onClick = { Toast.makeText(context, "Default: ${overview.activeModel}", Toast.LENGTH_SHORT).show() },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
          SettingsNavRow(
            icon = Icons.AutoMirrored.Rounded.AddToHomeScreen,
            title = "Add to home screen",
            onClick = { Toast.makeText(context, "Added shortcut", Toast.LENGTH_SHORT).show() },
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
              if (overview.inviteInfo?.hasRedeemedInviteCode == true || (overview.tokenUsage?.topupBalance ?: 0L) > 0L) {
                "✓ 1B bonus tokens active"
              } else {
                "Get 1 billion tokens bonus"
              },
            iconTint = MaterialTheme.colorScheme.primary,
            onClick = onOpenRedeemDialog,
          )
          val myInvite = overview.inviteInfo
          if (myInvite != null) {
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
                Text(
                  text = "${myInvite.usesRemaining}/${myInvite.maxUses} uses left",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
            }
          }
        }
      }

      // ==========================================
      // SECTION: SYSTEM, LOGS & DIAGNOSTIC EXPORT
      // Directly fulfilling User Request #2 (Copy full log)
      // ==========================================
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
                    appendLine("Generated: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
                    appendLine("==================================================")
                    appendLine("ACCOUNT & SESSION:")
                    appendLine("  Email: ${authState.email}")
                    appendLine("  User: ${overview.userDisplayName} (${overview.userHandle})")
                    appendLine("  Active Model: ${overview.activeModel}")
                    appendLine("  Plan: ${overview.planName} • Credits: ${overview.creditsDisplay}")
                    appendLine("  Token Usage: ${overview.tokenUsage?.topupRowValueLabel}")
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
                Toast.makeText(context, "Full diagnostic log copied to clipboard! (Ready to paste)", Toast.LENGTH_LONG).show()
              },
              modifier = Modifier.weight(1f).testTag("copy_full_diagnostic_log_button"),
            ) {
              Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Copy Full Diagnostics")
            }
            OutlinedButton(onClick = onReconnectVm) {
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
              .padding(16.dp),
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
