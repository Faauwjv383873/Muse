package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.network.StoredCookie
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.workspace.syncCookiesToWebView
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebAuthDialog(
  cookies: List<StoredCookie>,
  activeEmail: String,
  latestOtp: String?,
  onDismiss: () -> Unit,
  onSessionCaptured: () -> Unit,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current

  var pageProgress by remember { mutableIntStateOf(0) }
  var currentUrl by remember { mutableStateOf("https://muse.ai/") }
  var sessionDetected by remember { mutableStateOf(false) }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }

  fun hasMuseSessionCookie(): Boolean {
    val cm = CookieManager.getInstance()
    val raw = cm.getCookie("https://muse.ai") ?: return false
    return raw.split(";").any { part ->
      val trimmed = part.trim()
      trimmed.startsWith("hatch_sess=") && trimmed.substringAfter("hatch_sess=").isNotBlank()
    }
  }

  // Poll CookieManager while WebView is open so sign-up/login finishes automatically
  LaunchedEffect(Unit) {
    while (!sessionDetected) {
      delay(900L)
      if (hasMuseSessionCookie()) {
        sessionDetected = true
        CookieManager.getInstance().flush()
        onSessionCaptured()
      }
    }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Scaffold(
      topBar = {
        TopAppBar(
          colors =
            TopAppBarDefaults.topAppBarColors(
              containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
          navigationIcon = {
            IconButton(
              onClick = onDismiss,
              modifier = Modifier.testTag("close_web_auth_button"),
            ) {
              Icon(Icons.Rounded.Close, contentDescription = "Close browser")
            }
          },
          title = {
            Column {
              Text(
                text = "Browser Sign-Up (muse.ai)",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Lock,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(12.dp),
                )
                Text(
                  text = currentUrl,
                  style = MaterialTheme.typography.labelSmall,
                  fontFamily = JetBrainsMonoFontFamily,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          },
          actions = {
            IconButton(
              onClick = { webViewRef?.reload() },
              modifier = Modifier.testTag("reload_web_auth_button"),
            ) {
              Icon(Icons.Rounded.Refresh, contentDescription = "Reload")
            }
            TextButton(
              onClick = {
                CookieManager.getInstance().flush()
                if (hasMuseSessionCookie()) {
                  sessionDetected = true
                  onSessionCaptured()
                } else {
                  Toast.makeText(
                    context,
                    "সেশন এখনো তৈরি হয়নি — ব্রাউজারে সাইন-আপ সম্পূর্ণ করুন",
                    Toast.LENGTH_SHORT,
                  ).show()
                }
              },
              modifier = Modifier.testTag("check_web_auth_session_button"),
            ) {
              Text("Done")
            }
          },
        )
      },
    ) { innerPadding ->
      Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (pageProgress in 1..99) {
          LinearProgressIndicator(
            progress = { pageProgress / 100f },
            modifier = Modifier.fillMaxWidth().height(3.dp),
          )
        }

        // Helper bar for quick-copying email and Temp Mail OTP
        if (activeEmail.isNotBlank() || !latestOtp.isNullOrBlank()) {
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (activeEmail.isNotBlank()) {
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = MaterialTheme.colorScheme.surface,
                  onClick = {
                    clipboard.setText(AnnotatedString(activeEmail))
                    Toast.makeText(context, "Email copied: $activeEmail", Toast.LENGTH_SHORT).show()
                  },
                  modifier = Modifier.weight(1f),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.ContentCopy,
                      contentDescription = "Copy email",
                      tint = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(14.dp),
                    )
                    Text(
                      text = activeEmail,
                      style = MaterialTheme.typography.labelSmall,
                      fontFamily = JetBrainsMonoFontFamily,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }

              if (!latestOtp.isNullOrBlank()) {
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = MaterialTheme.colorScheme.primaryContainer,
                  onClick = {
                    clipboard.setText(AnnotatedString(latestOtp))
                    Toast.makeText(context, "OTP copied: $latestOtp", Toast.LENGTH_SHORT).show()
                  },
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.CheckCircle,
                      contentDescription = "Copy OTP",
                      tint = MaterialTheme.colorScheme.onPrimaryContainer,
                      modifier = Modifier.size(14.dp),
                    )
                    Text(
                      text = "OTP: $latestOtp",
                      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                      color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                  }
                }
              }
            }
          }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
          AndroidView(
            modifier = Modifier.fillMaxSize().testTag("muse_auth_webview"),
            factory = { ctx ->
              val cm = CookieManager.getInstance()
              cm.setAcceptCookie(true)
              cm.setCookie("https://muse.ai", "hatch_sess=; Path=/; Max-Age=0; Secure")
              cm.flush()
              syncCookiesToWebView(cookies.filterNot { it.name == "hatch_sess" })
              WebView(ctx).apply {
                cm.setAcceptThirdPartyCookies(this, true)

                settings.apply {
                  javaScriptEnabled = true
                  domStorageEnabled = true
                  databaseEnabled = true
                  useWideViewPort = true
                  loadWithOverviewMode = true
                  userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                }

                webChromeClient =
                  object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                      pageProgress = newProgress
                    }
                  }

                webViewClient =
                  object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                      view: WebView?,
                      request: WebResourceRequest?,
                    ): Boolean {
                      return false
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                      super.onPageFinished(view, url)
                      if (!url.isNullOrBlank()) {
                        currentUrl = url
                      }
                      CookieManager.getInstance().flush()
                      if (!sessionDetected && hasMuseSessionCookie()) {
                        sessionDetected = true
                        onSessionCaptured()
                      }
                    }
                  }

                loadUrl("https://muse.ai/")
                webViewRef = this
              }
            },
          )
        }
      }
    }

    DisposableEffect(Unit) {
      onDispose {
        webViewRef?.stopLoading()
        webViewRef?.destroy()
        webViewRef = null
      }
    }
  }
}
