package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.PostLoginCallResult
import com.example.network.StoredCookie
import com.example.ui.AuthUiState
import com.example.ui.components.CodeBlock
import com.example.ui.components.RawErrorBanner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalMuseExtendedColors

@Composable
fun DashboardScreen(
  uiState: AuthUiState,
  cookies: List<StoredCookie>,
  showInspectorButton: Boolean,
  onRefreshPostLogin: () -> Unit,
  onSignOut: () -> Unit,
  onOpenInspector: () -> Unit,
  onDismissError: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val extendedColors = LocalMuseExtendedColors.current
  val clipboard = LocalClipboardManager.current

  Column(
    modifier =
      modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Hero Identity Card
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, extendedColors.httpSuccess.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = extendedColors.httpSuccess,
                modifier = Modifier.size(24.dp),
              )
              Column {
                Text(
                  text = stringResource(R.string.dashboard_title),
                  style = MaterialTheme.typography.titleLarge,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                if (uiState.email.isNotBlank()) {
                  Text(
                    text = uiState.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }

            if (uiState.oidcFinalStatusCode != null) {
              Surface(
                shape = RoundedCornerShape(999.dp),
                color = extendedColors.httpSuccess.copy(alpha = 0.16f),
              ) {
                Text(
                  text = "OIDC ${uiState.oidcFinalStatusCode}",
                  style = MaterialTheme.typography.labelSmall,
                  color = extendedColors.httpSuccess,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
              }
            }
          }

          SessionValueRow(
            label = stringResource(R.string.account_id_label),
            value = uiState.frlAccountId ?: "(not returned)",
            onCopy = {
              uiState.frlAccountId?.let { clipboard.setText(AnnotatedString(it)) }
            },
          )

          SessionValueRow(
            label = stringResource(R.string.waterfall_id_label),
            value = uiState.waterfallId,
            onCopy = { clipboard.setText(AnnotatedString(uiState.waterfallId)) },
          )

          SessionValueRow(
            label = stringResource(R.string.csrf_token_label),
            value = uiState.csrfToken ?: "(none)",
            onCopy = {
              uiState.csrfToken?.let { clipboard.setText(AnnotatedString(it)) }
            },
          )

          if (!uiState.oidcFinalUrl.isNullOrBlank()) {
            SessionValueRow(
              label =
                if (uiState.isAccessWaitlist) "Meta OIDC Target (Geo-Gated / Waitlist)"
                else "Meta OIDC Redirect Target (Active)",
              value = uiState.oidcFinalUrl,
              onCopy = { clipboard.setText(AnnotatedString(uiState.oidcFinalUrl)) },
            )
          }

          if (showInspectorButton) {
            Button(
              onClick = onOpenInspector,
              shape = MaterialTheme.shapes.medium,
              contentPadding = PaddingValues(vertical = 12.dp),
              modifier = Modifier.fillMaxWidth().testTag("dashboard_open_inspector_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Http,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Text("Open Live API Inspector")
            }
          }
        }
      }

      RawErrorBanner(
        error = uiState.activeError,
        onDismiss = onDismissError,
        onOpenInspector = onOpenInspector,
      )

      // Step 4 Post-Login API Calls Card
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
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
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Text(
                text = stringResource(R.string.post_login_checks_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            IconButton(
              onClick = onRefreshPostLogin,
              modifier = Modifier.testTag("refresh_session_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.cd_refresh_session),
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }

          uiState.postLoginResults.forEach { call ->
            PostLoginCallItem(call = call)
          }
        }
      }

      // Active Persistent Cookies Card
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Cookie,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.size(20.dp),
            )
            Text(
              text = "${stringResource(R.string.cookies_title)} (${cookies.size})",
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }

          if (cookies.isEmpty()) {
            Text(
              text = stringResource(R.string.no_cookies_empty),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            cookies.forEachIndexed { idx, cookie ->
              CookieRowItem(
                cookie = cookie,
                onCopy = { clipboard.setText(AnnotatedString("${cookie.name}=${cookie.value}")) },
              )
              if (idx < cookies.lastIndex) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
              }
            }
          }
        }
      }

      OutlinedButton(
        onClick = onSignOut,
        shape = MaterialTheme.shapes.medium,
        colors =
          ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
        contentPadding = PaddingValues(vertical = 14.dp),
        modifier = Modifier.fillMaxWidth().testTag("sign_out_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.Logout,
          contentDescription = stringResource(R.string.cd_sign_out),
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.cd_sign_out), fontWeight = FontWeight.SemiBold)
      }

      Spacer(modifier = Modifier.height(14.dp))
    }
  }
}

@Composable
private fun SessionValueRow(
  label: String,
  value: String,
  onCopy: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = LocalMuseExtendedColors.current.codeSurface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(
          text = value,
          style = MaterialTheme.typography.bodySmall,
          fontFamily = JetBrainsMonoFontFamily,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
      IconButton(onClick = onCopy, modifier = Modifier.size(36.dp)) {
        Icon(
          imageVector = Icons.Rounded.ContentCopy,
          contentDescription = stringResource(R.string.cd_copy_value),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(16.dp),
        )
      }
    }
  }
}

@Composable
private fun PostLoginCallItem(call: PostLoginCallResult) {
  val extendedColors = LocalMuseExtendedColors.current
  var expanded by rememberSaveable(call.endpoint) { mutableStateOf(false) }

  val statusColor =
    when {
      call.isLoading -> MaterialTheme.colorScheme.primary
      call.isSuccess -> extendedColors.httpSuccess
      else -> extendedColors.httpError
    }

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = call.label,
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Surface(
              shape = RoundedCornerShape(6.dp),
              color = statusColor.copy(alpha = 0.16f),
            ) {
              Text(
                text =
                  when {
                    call.isLoading -> "PENDING"
                    call.statusCode != null -> "${call.statusCode}"
                    else -> "ERR"
                  },
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              )
            }
          }
          Text(
            text = "${call.method} ${call.endpoint}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        if (call.isLoading) {
          CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
          Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      AnimatedVisibility(visible = expanded && !call.isLoading) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
          CodeBlock(
            title = if (call.errorMessage != null) "Error / Raw Response" else "Response JSON",
            content = call.rawBody ?: call.errorMessage ?: "(no data)",
            accentColor = statusColor,
          )
        }
      }
    }
  }
}

@Composable
private fun CookieRowItem(
  cookie: StoredCookie,
  onCopy: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = cookie.name,
          style = MaterialTheme.typography.labelMedium,
          fontFamily = JetBrainsMonoFontFamily,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.primary,
        )
        Surface(
          shape = RoundedCornerShape(6.dp),
          color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        ) {
          Text(
            text = cookie.domain,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
          )
        }
        if (cookie.httpOnly) {
          Text(
            text = "HttpOnly",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (cookie.secure) {
          Text(
            text = "Secure",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary,
          )
        }
      }
      Text(
        text = cookie.value,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = JetBrainsMonoFontFamily,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
    IconButton(onClick = onCopy, modifier = Modifier.size(36.dp)) {
      Icon(
        imageVector = Icons.Rounded.ContentCopy,
        contentDescription = stringResource(R.string.cd_copy_value),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(16.dp),
      )
    }
  }
}
