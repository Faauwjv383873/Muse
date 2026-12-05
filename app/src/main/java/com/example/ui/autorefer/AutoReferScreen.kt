package com.example.ui.autorefer

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.network.autorefer.AutoReferLogEntry
import com.example.network.autorefer.AutoReferMailMode
import com.example.network.autorefer.AutoReferStatus
import com.example.network.autorefer.AutoReferUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AutoReferScreen(
  uiState: AutoReferUiState,
  onReferralCodeChange: (String) -> Unit,
  onTargetCountChange: (String) -> Unit,
  onSelectPresetCount: (Int) -> Unit,
  onSelectMailMode: (AutoReferMailMode) -> Unit = {},
  onUseMyInviteCode: () -> Unit,
  onStartAutoRefer: () -> Unit,
  onStopAutoRefer: () -> Unit,
  onClearLogs: () -> Unit,
  onDismissError: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val focusManager = LocalFocusManager.current

  val animatedProgress by animateFloatAsState(
    targetValue = uiState.progressFraction,
    animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing),
    label = "progressAnim",
  )

  LazyColumn(
    modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    // Header
    item(key = "header") {
      AutoReferHeader(
        status = uiState.status,
        onClearLogs = onClearLogs,
        hasLogs = uiState.logs.isNotEmpty(),
      )
    }

    // Error Alert
    if (!uiState.activeError.isNullOrBlank()) {
      item(key = "error_banner") {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.errorContainer,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth().testTag("auto_refer_error_banner"),
        ) {
          Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Error,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
              text = uiState.activeError,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier.weight(1f),
            )
            IconButton(
              onClick = onDismissError,
              modifier = Modifier.size(24.dp).testTag("dismiss_auto_refer_error"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Clear,
                contentDescription = "Dismiss error",
                tint = MaterialTheme.colorScheme.onErrorContainer,
              )
            }
          }
        }
      }
    }

    // Configuration Card
    item(key = "config_card") {
      ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().testTag("auto_refer_config_card"),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.primaryContainer,
              modifier = Modifier.size(36.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.CardGiftcard,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(20.dp),
                )
              }
            }
            Column {
              Text(
                text = "কনফিগারেশন / Configuration",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              )
              Text(
                text = "রেফার কোড ও কাঙ্ক্ষিত সংখ্যা প্রবেশ করান",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          // Referral Code Input
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
              value = uiState.referralCode,
              onValueChange = onReferralCodeChange,
              label = { Text("রেফার কোড (Referral Code)") },
              placeholder = { Text("যেমন: MUSE-9X2K") },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Rounded.CardGiftcard,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                )
              },
              trailingIcon = {
                if (uiState.referralCode.isNotBlank() && !uiState.isRunning) {
                  IconButton(onClick = { onReferralCodeChange("") }) {
                    Icon(imageVector = Icons.Rounded.Clear, contentDescription = "Clear code")
                  }
                }
              },
              singleLine = true,
              enabled = !uiState.isRunning,
              keyboardOptions =
                KeyboardOptions(
                  capitalization = KeyboardCapitalization.Characters,
                  imeAction = ImeAction.Next,
                ),
              modifier = Modifier.fillMaxWidth().testTag("referral_code_input"),
              shape = RoundedCornerShape(12.dp),
            )

            // Auto-fill from active account if available
            if (!uiState.myInviteCode.isNullOrBlank() && !uiState.isRunning) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                modifier =
                  Modifier.clickable { onUseMyInviteCode() }.fillMaxWidth().testTag("use_my_code_chip"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = "আপনার অ্যাকাউন্ট কোড: ${uiState.myInviteCode} (ক্লিক করে বসান)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                  )
                }
              }
            }
          }

          // Target Referrals Count
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = uiState.targetCountInput,
              onValueChange = onTargetCountChange,
              label = { Text("কয়টি রেফার নিতে চান (Number of Referrals)") },
              placeholder = { Text("যেমন: 5") },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Rounded.AutoAwesome,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                )
              },
              singleLine = true,
              enabled = !uiState.isRunning,
              keyboardOptions =
                KeyboardOptions(
                  keyboardType = KeyboardType.Number,
                  imeAction = ImeAction.Done,
                ),
              keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
              modifier = Modifier.fillMaxWidth().testTag("referral_count_input"),
              shape = RoundedCornerShape(12.dp),
            )

            // Preset Quick Select Chips
            FlowRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = "দ্রুত সিলেক্ট:",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterVertically),
              )
              listOf(1, 3, 5, 10, 20).forEach { preset ->
                FilterChip(
                  selected = uiState.targetCount == preset,
                  onClick = {
                    if (!uiState.isRunning) onSelectPresetCount(preset)
                  },
                  label = { Text("$preset টি") },
                  enabled = !uiState.isRunning,
                  modifier = Modifier.testTag("preset_count_$preset"),
                )
              }
            }
          }

          // Mail Provider Selection
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "মেইল সার্ভার / Mail Provider",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              AutoReferMailMode.entries.forEach { mode ->
                FilterChip(
                  selected = uiState.mailMode == mode,
                  onClick = {
                    if (!uiState.isRunning) onSelectMailMode(mode)
                  },
                  label = { Text(mode.label, maxLines = 1) },
                  enabled = !uiState.isRunning,
                  modifier = Modifier.testTag("mail_mode_${mode.name.lowercase()}"),
                )
              }
            }
          }

          // Action Button
          if (uiState.isRunning) {
            Button(
              onClick = onStopAutoRefer,
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = MaterialTheme.colorScheme.error,
                  contentColor = MaterialTheme.colorScheme.onError,
                ),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.fillMaxWidth().height(52.dp).testTag("stop_auto_refer_button"),
            ) {
              Icon(imageVector = Icons.Rounded.Stop, contentDescription = null)
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = "অটো রেফার থামান (Stop)",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              )
            }
          } else {
            Button(
              onClick = {
                focusManager.clearFocus()
                onStartAutoRefer()
              },
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.fillMaxWidth().height(52.dp).testTag("start_auto_refer_button"),
            ) {
              Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null)
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = "অটো রেফার শুরু করুন (Start Auto Refer)",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              )
            }
          }
        }
      }
    }

    // Live Execution Status Card
    item(key = "live_status_card") {
      AnimatedVisibility(visible = uiState.isRunning || uiState.status == AutoReferStatus.COMPLETED) {
        ElevatedCard(
          shape = RoundedCornerShape(20.dp),
          colors =
            androidx.compose.material3.CardDefaults.elevatedCardColors(
              containerColor =
                if (uiState.status == AutoReferStatus.COMPLETED)
                  MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
          modifier = Modifier.fillMaxWidth().testTag("live_status_card"),
        ) {
          Column(
            modifier = Modifier.padding(18.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                if (uiState.isRunning) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary,
                  )
                } else {
                  Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                  )
                }
                Text(
                  text =
                    if (uiState.isRunning) "চলমান রেফার: ${uiState.currentIteration} / ${uiState.targetCount}"
                    else "সম্পন্ন হয়েছে! (${uiState.completedCount} সফল)",
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
              }

              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary,
              ) {
                Text(
                  text = "${(animatedProgress * 100).toInt()}%",
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                  color = MaterialTheme.colorScheme.onPrimary,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
              }
            }

            LinearProgressIndicator(
              progress = { animatedProgress },
              modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            )

            if (uiState.currentStepText.isNotBlank()) {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.HourglassEmpty,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = uiState.currentStepText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                  )
                }
              }
            }

            if (!uiState.currentEmail.isNullOrBlank()) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "অস্থায়ী ইমেইল: ${uiState.currentEmail}",
                  style = MaterialTheme.typography.labelSmall,
                  fontFamily = FontFamily.Monospace,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                IconButton(
                  onClick = {
                    clipboard.setText(AnnotatedString(uiState.currentEmail))
                    Toast.makeText(context, "ইমেইল কপি করা হয়েছে", Toast.LENGTH_SHORT).show()
                  },
                  modifier = Modifier.size(24.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy email",
                    modifier = Modifier.size(14.dp),
                  )
                }
              }
            }

            if (!uiState.currentOtp.isNullOrBlank()) {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth().testTag("auto_refer_live_otp"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = "প্রাপ্ত OTP কোড: ${uiState.currentOtp}",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                  )
                  IconButton(
                    onClick = {
                      clipboard.setText(AnnotatedString(uiState.currentOtp))
                      Toast.makeText(context, "OTP কপি করা হয়েছে", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(24.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.ContentCopy,
                      contentDescription = "Copy OTP",
                      tint = MaterialTheme.colorScheme.onSecondaryContainer,
                      modifier = Modifier.size(14.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    // Statistics Cards Row
    item(key = "stats_row") {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        StatCard(
          title = "টার্গেট (Target)",
          count = uiState.targetCount,
          color = MaterialTheme.colorScheme.secondary,
          modifier = Modifier.weight(1f),
        )
        StatCard(
          title = "সফল (Success)",
          count = uiState.completedCount,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.weight(1f),
        )
        StatCard(
          title = "ব্যর্থ (Failed)",
          count = uiState.failedCount,
          color = MaterialTheme.colorScheme.error,
          modifier = Modifier.weight(1f),
        )
      }
    }

    // Activity Log Section Header
    item(key = "logs_header") {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "রেফারেল হিস্ট্রি / Activity Log (${uiState.logs.size})",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
        if (uiState.logs.isNotEmpty()) {
          TextButton(
            onClick = onClearLogs,
            enabled = !uiState.isRunning,
            modifier = Modifier.testTag("clear_logs_button"),
          ) {
            Icon(imageVector = Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("লগ মুছুন")
          }
        }
      }
    }

    // Activity Logs List or Empty State
    if (uiState.logs.isEmpty()) {
      item(key = "logs_empty") {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
          modifier = Modifier.fillMaxWidth().testTag("auto_refer_empty_state"),
        ) {
          Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.CardGiftcard,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.outline,
              modifier = Modifier.size(44.dp),
            )
            Text(
              text = "এখনও কোনো অটো রেফার চালানো হয়নি",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = "উপরে আপনার রেফারেল কোড ও সংখ্যা দিয়ে 'শুরু করুন' বাটনে চাপ দিন। স্বয়ংক্রিয়ভাবে একাউন্ট তৈরি ও ওটিপি ভেরিফিকেশন সম্পন্ন হবে।",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.outline,
              textAlign = TextAlign.Center,
            )
          }
        }
      }
    } else {
      items(
        items = uiState.logs,
        key = { it.id },
      ) { logEntry ->
        ReferralLogRow(log = logEntry)
      }
    }
  }
}

@Composable
private fun AutoReferHeader(
  status: AutoReferStatus,
  onClearLogs: () -> Unit,
  hasLogs: Boolean,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "অটো রেফার (Auto Refer)",
          style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        Surface(
          shape = RoundedCornerShape(8.dp),
          color =
            when (status) {
              AutoReferStatus.RUNNING -> MaterialTheme.colorScheme.primaryContainer
              AutoReferStatus.COMPLETED -> MaterialTheme.colorScheme.tertiaryContainer
              AutoReferStatus.STOPPED -> MaterialTheme.colorScheme.errorContainer
              else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ) {
          Text(
            text =
              when (status) {
                AutoReferStatus.RUNNING -> "চলমান (Active)"
                AutoReferStatus.COMPLETED -> "সম্পন্ন (Done)"
                AutoReferStatus.STOPPED -> "বন্ধ (Stopped)"
                else -> "প্রস্তুত (Idle)"
              },
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color =
              when (status) {
                AutoReferStatus.RUNNING -> MaterialTheme.colorScheme.onPrimaryContainer
                AutoReferStatus.COMPLETED -> MaterialTheme.colorScheme.onTertiaryContainer
                AutoReferStatus.STOPPED -> MaterialTheme.colorScheme.onErrorContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          )
        }
      }
      Text(
        text = "স্বয়ংক্রিয় রেফারেল অ্যাকাউন্ট ও কোড রিডেম্পশন সিস্টেম",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun StatCard(
  title: String,
  count: Int,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = "$count",
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = color,
      )
    }
  }
}

@Composable
private fun ReferralLogRow(
  log: AutoReferLogEntry,
) {
  val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
  val timeStr = timeFormat.format(Date(log.timestampMs))

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border =
      BorderStroke(
        1.dp,
        if (log.isSuccess) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
        else MaterialTheme.colorScheme.error.copy(alpha = 0.3f),
      ),
    modifier = Modifier.fillMaxWidth().testTag("referral_log_item_${log.iterationIndex}"),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Surface(
        shape = CircleShape,
        color =
          if (log.isSuccess) MaterialTheme.colorScheme.primaryContainer
          else MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.size(36.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = if (log.isSuccess) Icons.Rounded.CheckCircle else Icons.Rounded.Error,
            contentDescription = null,
            tint = if (log.isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp),
          )
        }
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "রেফারেল #${log.iterationIndex} • ${log.code}",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = timeStr,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
          )
        }

        Text(
          text = log.email,
          style = MaterialTheme.typography.bodySmall,
          fontFamily = FontFamily.Monospace,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )

        Text(
          text = log.message,
          style = MaterialTheme.typography.labelSmall,
          color =
            if (log.isSuccess) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.error,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
