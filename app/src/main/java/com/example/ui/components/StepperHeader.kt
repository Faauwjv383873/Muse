package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.MuseApiErrorDetail
import com.example.ui.AuthStage
import com.example.ui.InitPhase
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalMuseExtendedColors

@Composable
fun MuseAuthHeader(
  activeStage: AuthStage,
  initPhase: InitPhase,
  requestCount: Int,
  errorCount: Int,
  showInspectorShortcut: Boolean,
  onOpenInspector: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val extendedColors = LocalMuseExtendedColors.current
  Column(
    modifier =
      modifier
        .fillMaxWidth()
        .background(
          Brush.verticalGradient(
            colors =
              listOf(
                MaterialTheme.colorScheme.surfaceContainerLow,
                MaterialTheme.colorScheme.background,
              )
          )
        )
        .padding(horizontal = 20.dp, vertical = 14.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.weight(1f),
      ) {
        MuseBrandGlyph(modifier = Modifier.size(38.dp))
        Column {
          Text(
            text = stringResource(R.string.brand_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
          )
          Text(
            text = stringResource(R.string.brand_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      if (showInspectorShortcut) {
        Surface(
          shape = RoundedCornerShape(999.dp),
          color =
            if (errorCount > 0) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
          border =
            BorderStroke(
              1.dp,
              if (errorCount > 0) MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
              else MaterialTheme.colorScheme.outline,
            ),
          modifier =
            Modifier
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(999.dp))
              .clickable(onClick = onOpenInspector)
              .testTag("header_inspector_button"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Http,
              contentDescription = stringResource(R.string.cd_open_inspector),
              tint =
                if (errorCount > 0) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = "$requestCount",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            if (errorCount > 0) {
              Box(
                modifier =
                  Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(extendedColors.httpError)
              )
            }
          }
        }
      }
    }

    Spacer(modifier = Modifier.height(14.dp))

    PipelineStepper(activeStage = activeStage, initPhase = initPhase)
  }
}

@Composable
private fun PipelineStepper(activeStage: AuthStage, initPhase: InitPhase) {
  val extendedColors = LocalMuseExtendedColors.current
  val stepLabels =
    listOf(
      stringResource(R.string.step_init),
      stringResource(R.string.step_email),
      when (activeStage) {
        AuthStage.REGISTER_COMPLETION -> "Sign-Up"
        AuthStage.ACCOUNT_SELECTION -> stringResource(R.string.step_account)
        else -> stringResource(R.string.step_otp)
      },
      stringResource(R.string.step_oidc),
      stringResource(R.string.step_dashboard),
    )

  val activeIndex =
    when {
      activeStage == AuthStage.DASHBOARD -> 4
      activeStage == AuthStage.OIDC -> 3
      activeStage == AuthStage.OTP ||
        activeStage == AuthStage.ACCOUNT_SELECTION ||
        activeStage == AuthStage.REGISTER_COMPLETION -> 2
      initPhase == InitPhase.READY -> 1
      else -> 0
    }

  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    stepLabels.forEachIndexed { index, label ->
      val isCompleted = index < activeIndex || (activeStage == AuthStage.DASHBOARD && index == 4)
      val isCurrent = index == activeIndex && !(activeStage == AuthStage.DASHBOARD && index == 4)
      val isFailed = index == 0 && initPhase == InitPhase.FAILED
      val isWarn = index == 0 && initPhase == InitPhase.NO_CSRF

      val dotColor =
        when {
          isFailed -> extendedColors.httpError
          isWarn -> extendedColors.httpRedirect
          isCompleted -> extendedColors.httpSuccess
          isCurrent -> MaterialTheme.colorScheme.primary
          else -> MaterialTheme.colorScheme.outline
        }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.weight(1f),
      ) {
        Box(
          contentAlignment = Alignment.Center,
          modifier =
            Modifier
              .size(24.dp)
              .clip(CircleShape)
              .background(
                if (isCompleted || isCurrent || isFailed) dotColor.copy(alpha = 0.18f)
                else MaterialTheme.colorScheme.surfaceContainer
              ),
        ) {
          if (isCompleted) {
            Icon(
              imageVector = Icons.Rounded.Check,
              contentDescription = null,
              tint = dotColor,
              modifier = Modifier.size(14.dp),
            )
          } else {
            val scale by animateFloatAsState(targetValue = if (isCurrent) 1f else 0.7f, label = "dot")
            Box(
              modifier =
                Modifier
                  .size((10 * scale).dp)
                  .clip(CircleShape)
                  .background(dotColor)
            )
          }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color =
            if (isCurrent || isCompleted) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (index < stepLabels.lastIndex) {
        HorizontalDivider(
          modifier = Modifier.width(10.dp).padding(bottom = 16.dp),
          thickness = 1.5.dp,
          color =
            if (index < activeIndex) extendedColors.httpSuccess.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.outlineVariant,
        )
      }
    }
  }
}

@Composable
fun MuseBrandGlyph(modifier: Modifier = Modifier) {
  val primary = MaterialTheme.colorScheme.primary
  val secondary = MaterialTheme.colorScheme.secondary
  val surface = MaterialTheme.colorScheme.surfaceContainerHigh

  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    drawCircle(color = surface, radius = w / 2f)
    drawCircle(
      brush = Brush.linearGradient(listOf(primary, secondary)),
      radius = (w / 2f) - 2.dp.toPx(),
      style = Stroke(width = 2.dp.toPx()),
    )

    val path =
      Path().apply {
        moveTo(w * 0.24f, h * 0.66f)
        lineTo(w * 0.24f, h * 0.34f)
        lineTo(w * 0.50f, h * 0.56f)
        lineTo(w * 0.76f, h * 0.34f)
        lineTo(w * 0.76f, h * 0.66f)
      }
    drawPath(
      path = path,
      brush = Brush.linearGradient(listOf(primary, secondary), Offset.Zero, Offset(w, h)),
      style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
    )
  }
}

@Composable
fun RawErrorBanner(
  error: MuseApiErrorDetail?,
  onDismiss: () -> Unit,
  onOpenInspector: () -> Unit,
  onOpenWebAuth: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val clipboard = LocalClipboardManager.current
  AnimatedVisibility(visible = error != null, modifier = modifier) {
    if (error != null) {
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth().testTag("raw_error_banner"),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
              )
              Text(
                text =
                  buildString {
                    if (error.statusCode != null) append("HTTP ${error.statusCode} • ")
                    append(error.statusMessage)
                  },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer,
              )
            }
            TextButton(
              onClick = {
                clipboard.setText(
                  AnnotatedString("${error.endpoint}\n${error.statusCode ?: ""} ${error.statusMessage}\n${error.rawBody}")
                )
              },
              colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
            ) {
              Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = stringResource(R.string.cd_copy_value),
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(4.dp))
              Text("Copy")
            }
          }

          Text(
            text = error.endpoint,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
          )

          Surface(
            shape = MaterialTheme.shapes.small,
            color = LocalMuseExtendedColors.current.codeSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = error.rawBody,
              style = MaterialTheme.typography.bodySmall,
              fontFamily = JetBrainsMonoFontFamily,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.padding(10.dp),
            )
          }

          if (error.statusCode == 403 || error.rawBody.contains("registrationBlocked", ignoreCase = true)) {
            val isRegBlocked = error.rawBody.contains("registrationBlocked", ignoreCase = true)
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Text(
                  text = if (isRegBlocked) "⚠️ রেজিস্ট্রেশন ব্লক হয়েছে / Registration Blocked:" else "HTTP 403 Forbidden:",
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                  color = MaterialTheme.colorScheme.error,
                )
                Text(
                  text =
                    if (isRegBlocked) {
                      "Meta/Muse অ্যাকাউন্ট তৈরির সময় এই এরর দেয় কারণ:\n" +
                        "১. বয়স অবশ্যই ১৮ বছর বা তার বেশি হতে হবে (১৮+ তারিখ যেমন 2000-01-01 বাছুন)।\n" +
                        "২. ফোনে VPN চালু থাকলে তা Meta WAF ব্লক করে (ভিপিএন বন্ধ বা লোকেশন পরিবর্তন করুন)।\n" +
                        "৩. নাম খালি থাকা যাবে না। নিচে Change Email দিয়ে নতুন করে চেষ্টা করুন।"
                    } else {
                      "HTTP 403 Forbidden usually means muse.ai rejected the CSRF token/cookie (hatch_native_auth_csrf) or the edge/WAF blocked this network/emulator IP. Tap \"Inspect HTTP\" to view the exact Request Headers, Cookie, and Set-Cookie values."
                    },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onErrorContainer,
                )
                if (onOpenWebAuth != null) {
                  Spacer(Modifier.height(6.dp))
                  Button(
                    onClick = onOpenWebAuth,
                    modifier = Modifier.fillMaxWidth().testTag("error_banner_web_auth_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Language,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("ব্রাউজার (WebView) দিয়ে সাইন-আপ করুন")
                  }
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButton(onClick = onDismiss) { Text("Dismiss") }
            TextButton(onClick = onOpenInspector) { Text("Inspect HTTP") }
          }
        }
      }
    }
  }
}
