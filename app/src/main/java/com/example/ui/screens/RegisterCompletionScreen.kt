package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.AuthUiState
import com.example.ui.components.RawErrorBanner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalMuseExtendedColors

@Composable
fun RegisterCompletionScreen(
  uiState: AuthUiState,
  onFirstNameChange: (String) -> Unit,
  onLastNameChange: (String) -> Unit,
  onDobChange: (String) -> Unit,
  onSubmit: () -> Unit,
  onBackToEmail: () -> Unit,
  onDismissError: () -> Unit,
  onOpenInspector: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = !uiState.isLoading) {
    onBackToEmail()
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
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, extendedColors.httpSuccess.copy(alpha = 0.45f)),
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
              imageVector = Icons.Rounded.PersonAdd,
              contentDescription = null,
              tint = extendedColors.httpSuccess,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = "Sign-Up Required • registration_state=completion_required",
              style = MaterialTheme.typography.labelMedium,
              color = extendedColors.httpSuccess,
            )
          }
          Text(
            text = "Contact: ${uiState.maskedContact ?: uiState.email} • flow=register",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Text(
            text = stringResource(R.string.register_screen_heading),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.register_screen_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          if (uiState.requiresName) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              OutlinedTextField(
                value = uiState.firstName,
                onValueChange = onFirstNameChange,
                label = { Text(stringResource(R.string.first_name_label)) },
                leadingIcon = { Icon(Icons.Rounded.Badge, contentDescription = null) },
                singleLine = true,
                enabled = !uiState.isLoading,
                keyboardOptions =
                  KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next,
                  ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.weight(1f).testTag("first_name_input"),
              )
              OutlinedTextField(
                value = uiState.lastName,
                onValueChange = onLastNameChange,
                label = { Text(stringResource(R.string.last_name_label)) },
                singleLine = true,
                enabled = !uiState.isLoading,
                keyboardOptions =
                  KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next,
                  ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.weight(1f).testTag("last_name_input"),
              )
            }
          }

          OutlinedTextField(
            value = uiState.dateOfBirth,
            onValueChange = onDobChange,
            label = { Text(stringResource(R.string.dob_label)) },
            placeholder = { Text("2002-05-14", fontFamily = JetBrainsMonoFontFamily) },
            leadingIcon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = null) },
            singleLine = true,
            enabled = !uiState.isLoading,
            keyboardOptions =
              KeyboardOptions(
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Done,
              ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().testTag("dob_input"),
          )

          val tosClause =
            uiState.pendingTos?.clause?.joinToString("") { it.text }.orEmpty()
          if (tosClause.isNotBlank()) {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.surfaceContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Text(
                  text = tosClause,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                uiState.pendingTos?.contentVersion?.let { ver ->
                  Text(
                    text = "tos_content_version: $ver",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
            }
          }

          Button(
            onClick = onSubmit,
            enabled = !uiState.isLoading,
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(vertical = 15.dp),
            modifier = Modifier.fillMaxWidth().testTag("complete_signup_button"),
          ) {
            if (uiState.isLoading) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
              Spacer(Modifier.width(10.dp))
              Text(uiState.loadingLabel ?: "Completing sign-up…")
            } else {
              Text(
                text = stringResource(R.string.btn_complete_signup),
                fontWeight = FontWeight.SemiBold,
              )
            }
          }

          TextButton(
            onClick = onBackToEmail,
            enabled = !uiState.isLoading,
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.cd_back),
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.btn_change_email))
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
