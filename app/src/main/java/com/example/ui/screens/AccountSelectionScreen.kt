package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.SelectableAccount
import com.example.ui.AuthUiState
import com.example.ui.components.RawErrorBanner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalMuseExtendedColors

@Composable
fun AccountSelectionScreen(
  uiState: AuthUiState,
  onSelectAccount: (String) -> Unit,
  onBackToEmail: () -> Unit,
  onDismissError: () -> Unit,
  onOpenInspector: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = !uiState.isLoading) {
    onBackToEmail()
  }

  val extendedColors = LocalMuseExtendedColors.current
  val accounts = uiState.selectableAccounts
  var chosenAccountId by rememberSaveable(accounts) {
    mutableStateOf(
      uiState.selectedAccountId ?: accounts.firstOrNull()?.accountId ?: ""
    )
  }

  val chosenAccount = accounts.firstOrNull { it.accountId == chosenAccountId } ?: accounts.firstOrNull()
  val primaryProfileName =
    chosenAccount?.profiles?.firstOrNull()?.displayName?.takeIf { it.isNotBlank() }
      ?: uiState.email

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
      // Parsed confirm-otp 200 OK status badge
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
              imageVector = Icons.Rounded.VerifiedUser,
              contentDescription = null,
              tint = extendedColors.httpSuccess,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = "200 OK • registration_state=account_selection_required",
              style = MaterialTheme.typography.labelMedium,
              color = extendedColors.httpSuccess,
            )
          }
          Text(
            text =
              "email=${uiState.email} • accounts=${accounts.size} • muse_link_transparency=${uiState.museLinkTransparency}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // Main Account Chooser Card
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
            text = stringResource(R.string.account_select_heading),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.account_select_description, uiState.email),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          if (uiState.museLinkTransparency) {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Info,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = stringResource(R.string.account_select_transparency_note),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }

          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            accounts.forEach { account ->
              SelectableAccountCard(
                account = account,
                isSelected = account.accountId == chosenAccount?.accountId,
                enabled = !uiState.isLoading,
                onClick = { chosenAccountId = account.accountId },
              )
            }
          }

          Button(
            onClick = {
              chosenAccount?.let { onSelectAccount(it.accountId) }
            },
            enabled = !uiState.isLoading && chosenAccount != null,
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(vertical = 15.dp),
            modifier = Modifier.fillMaxWidth().testTag("select_account_button"),
          ) {
            if (uiState.isLoading) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
              Spacer(Modifier.width(10.dp))
              Text(uiState.loadingLabel ?: stringResource(R.string.account_select_loading))
            } else {
              Text(
                text = stringResource(R.string.btn_continue_as_account, primaryProfileName),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Spacer(Modifier.width(8.dp))
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
            }
          }

          TextButton(
            onClick = onBackToEmail,
            enabled = !uiState.isLoading,
            modifier = Modifier.testTag("account_select_change_email_button"),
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

@Composable
private fun SelectableAccountCard(
  account: SelectableAccount,
  isSelected: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  val primaryProfile = account.profiles.firstOrNull()
  val displayName = primaryProfile?.displayName?.takeIf { it.isNotBlank() } ?: "Account #${account.accountId}"
  val initials =
    displayName
      .split(" ")
      .filter { it.isNotBlank() }
      .take(2)
      .joinToString("") { it.first().uppercaseChar().toString() }
      .ifEmpty { "M" }
  val platforms =
    account.profiles
      .mapNotNull { it.platform?.uppercase() }
      .distinct()
      .joinToString(" • ")
      .ifEmpty { "META ACCOUNT" }
  val statusLabel = account.accountStatus ?: "active"

  Surface(
    shape = MaterialTheme.shapes.medium,
    color =
      if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
      else MaterialTheme.colorScheme.surfaceContainer,
    border =
      BorderStroke(
        width = if (isSelected) 1.5.dp else 1.dp,
        color =
          if (isSelected) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.outlineVariant,
      ),
    modifier =
      Modifier
        .fillMaxWidth()
        .minimumInteractiveComponentSize()
        .clip(MaterialTheme.shapes.medium)
        .clickable(enabled = enabled, onClick = onClick)
        .testTag("account_card_${account.accountId}"),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(
        contentAlignment = Alignment.Center,
        modifier =
          Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(
              Brush.linearGradient(
                listOf(
                  MaterialTheme.colorScheme.primary,
                  MaterialTheme.colorScheme.secondary,
                )
              )
            ),
      ) {
        if (initials.isNotBlank()) {
          Text(
            text = initials,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimary,
          )
        } else {
          Icon(
            imageVector = Icons.Rounded.AccountCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
          )
        }
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
          text = displayName,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "$platforms • id=${account.accountId} • $statusLabel",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFontFamily,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Icon(
        imageVector =
          if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
        contentDescription = null,
        tint =
          if (isSelected) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.outline,
        modifier = Modifier.size(22.dp),
      )
    }
  }
}
