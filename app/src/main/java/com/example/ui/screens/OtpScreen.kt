package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.AuthUiState
import com.example.ui.components.RawErrorBanner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalMuseExtendedColors

@Composable
fun OtpScreen(
  uiState: AuthUiState,
  onOtpChange: (String) -> Unit,
  onRememberDeviceChange: (Boolean) -> Unit,
  onVerifyOtp: () -> Unit,
  onResendOtp: () -> Unit,
  onChangeEmail: () -> Unit,
  onDismissError: () -> Unit,
  onOpenInspector: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = !uiState.isLoading) {
    onChangeEmail()
  }

  val extendedColors = LocalMuseExtendedColors.current

  Column(
    modifier =
      modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Parsed send-otp 201 Response Card
      uiState.sendOtpResponse?.let { otpMeta ->
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, extendedColors.httpSuccess.copy(alpha = 0.4f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.MarkEmailRead,
                contentDescription = null,
                tint = extendedColors.httpSuccess,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = "201 Created • /api/auth/native/send-otp",
                style = MaterialTheme.typography.labelMedium,
                color = extendedColors.httpSuccess,
              )
            }
            Text(
              text =
                "state=${otpMeta.registrationState ?: "?"} • flow=${otpMeta.flow ?: "?"} • has_account=${otpMeta.hasMuseAccount ?: "?"} • pw_login=${otpMeta.passwordLoginAvailable ?: "?"}",
              style = MaterialTheme.typography.labelSmall,
              fontFamily = JetBrainsMonoFontFamily,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      // Main OTP Entry Card
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          Text(
            text = stringResource(R.string.otp_screen_heading),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.otp_screen_description, uiState.email),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          // Visual 6-digit slot display
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            repeat(6) { index ->
              val char = uiState.otpCode.getOrNull(index)?.toString() ?: ""
              val isFocused = uiState.otpCode.length == index
              Surface(
                shape = MaterialTheme.shapes.small,
                color = extendedColors.codeSurface,
                border =
                  BorderStroke(
                    width = if (isFocused) 1.5.dp else 1.dp,
                    color =
                      when {
                        char.isNotEmpty() -> MaterialTheme.colorScheme.primary
                        isFocused -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.outline
                      },
                  ),
                modifier = Modifier.weight(1f).height(52.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Text(
                    text = char.ifEmpty { "•" },
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = JetBrainsMonoFontFamily,
                    textAlign = TextAlign.Center,
                    color =
                      if (char.isNotEmpty()) MaterialTheme.colorScheme.onSurface
                      else MaterialTheme.colorScheme.outline,
                  )
                }
              }
            }
          }

          OutlinedTextField(
            value = uiState.otpCode,
            onValueChange = onOtpChange,
            label = { Text(stringResource(R.string.otp_label)) },
            placeholder = { Text("123456", fontFamily = JetBrainsMonoFontFamily) },
            singleLine = true,
            enabled = !uiState.isLoading,
            keyboardOptions =
              KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
              ),
            keyboardActions = KeyboardActions(onDone = { onVerifyOtp() }),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().testTag("otp_input"),
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = stringResource(R.string.remember_device_label),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "remember_device=${uiState.rememberDevice}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = uiState.rememberDevice,
              onCheckedChange = onRememberDeviceChange,
              enabled = !uiState.isLoading,
              modifier = Modifier.testTag("remember_device_switch"),
            )
          }

          Button(
            onClick = onVerifyOtp,
            enabled = !uiState.isLoading && uiState.otpCode.length == 6,
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(vertical = 15.dp),
            modifier = Modifier.fillMaxWidth().testTag("verify_otp_button"),
          ) {
            if (uiState.isLoading) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
              Spacer(Modifier.width(10.dp))
              Text(uiState.loadingLabel ?: "Confirming OTP…")
            } else {
              Icon(
                imageVector = Icons.Rounded.LockOpen,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Text(
                text = stringResource(R.string.btn_verify_otp),
                fontWeight = FontWeight.SemiBold,
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButton(
              onClick = onChangeEmail,
              enabled = !uiState.isLoading,
              modifier = Modifier.testTag("change_email_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.cd_back),
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(stringResource(R.string.btn_change_email))
            }

            OutlinedButton(
              onClick = onResendOtp,
              enabled = !uiState.isLoading,
              modifier = Modifier.testTag("resend_otp_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(stringResource(R.string.btn_resend_otp))
            }
          }
        }
      }

      RawErrorBanner(
        error = uiState.activeError,
        onDismiss = onDismissError,
        onOpenInspector = onOpenInspector,
      )

      Spacer(modifier = Modifier.height(12.dp))
    }
  }
}
