package com.example.ui.workspace

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.network.StoredCookie
import com.example.network.workspace.VoiceCallPhase
import com.example.network.workspace.VoiceCallUiState

private const val VOICE_ANDROID_CHROME_UA =
  "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36"

private const val VOICE_HOOK_JS = """
(function() {
  if (window.__museVoiceHooked) return;
  window.__museVoiceHooked = true;
  window.__museAudioTracks = window.__museAudioTracks || [];
  window.__museMuted = !!window.__museMuted;
  window.__museCallClicked = false;

  if (navigator.mediaDevices && navigator.mediaDevices.getUserMedia) {
    const origGetUserMedia = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);
    navigator.mediaDevices.getUserMedia = async function(constraints) {
      const stream = await origGetUserMedia(constraints);
      try {
        stream.getAudioTracks().forEach(function(track) {
          window.__museAudioTracks.push(track);
          track.enabled = !window.__museMuted;
        });
        if (window.MuseVoiceBridge && window.MuseVoiceBridge.onVoiceState) {
          window.MuseVoiceBridge.onVoiceState(true, window.__museMuted ? "Mic muted" : "Live");
        }
      } catch (e) {}
      return stream;
    };
  }

  window.__museSetMuted = function(muted) {
    window.__museMuted = !!muted;
    (window.__museAudioTracks || []).forEach(function(t) {
      try { t.enabled = !window.__museMuted; } catch (e) {}
    });
    const muteBtns = Array.from(document.querySelectorAll('button,[role="button"]')).filter(function(el) {
      const lbl = ((el.getAttribute('aria-label') || '') + ' ' + (el.innerText || '')).toLowerCase();
      return lbl.includes('mute') || lbl.includes('microphone') || lbl.includes('unmute');
    });
    muteBtns.forEach(function(btn) {
      const lbl = (btn.getAttribute('aria-label') || '').toLowerCase();
      const wantsUnmute = lbl.includes('unmute');
      if ((window.__museMuted && !wantsUnmute) || (!window.__museMuted && wantsUnmute)) {
        try { btn.click(); } catch (e) {}
      }
    });
  };

  window.__museEndCall = function() {
    const endBtns = Array.from(document.querySelectorAll('button,[role="button"]')).filter(function(el) {
      const lbl = ((el.getAttribute('aria-label') || '') + ' ' + (el.innerText || '')).toLowerCase();
      return lbl.includes('end call') || lbl.includes('hang up') || lbl.includes('leave call');
    });
    endBtns.forEach(function(btn) {
      try { btn.click(); } catch (e) {}
    });
    (window.__museAudioTracks || []).forEach(function(t) {
      try { t.stop(); } catch (e) {}
    });
    window.__museAudioTracks = [];
  };

  window.__museTryStartCall = function() {
    if (window.__museAudioTracks.length > 0) {
      if (window.MuseVoiceBridge && window.MuseVoiceBridge.onVoiceState) {
        window.MuseVoiceBridge.onVoiceState(true, window.__museMuted ? "Mic muted" : "Live");
      }
      return true;
    }
    const candidates = Array.from(document.querySelectorAll('button,[role="button"]'));
    const talkBtn = candidates.find(function(el) {
      const txt = ((el.getAttribute('aria-label') || '') + ' ' + (el.getAttribute('title') || '') + ' ' + (el.innerText || '')).toLowerCase();
      return txt.includes('talk to muse') || txt.includes('start voice') || txt.includes('voice call') || txt.includes('live conversation');
    });
    if (talkBtn && !window.__museCallClicked) {
      window.__museCallClicked = true;
      try { talkBtn.click(); } catch (e) {}
      if (window.MuseVoiceBridge && window.MuseVoiceBridge.onVoiceState) {
        window.MuseVoiceBridge.onVoiceState(false, "Starting live audio…");
      }
      return true;
    }
    return false;
  };

  let attempts = 0;
  const pollTimer = setInterval(function() {
    attempts++;
    const started = window.__museTryStartCall();
    if (started || attempts >= 18) {
      clearInterval(pollTimer);
    }
  }, 700);
})();
"""

fun syncCookiesToWebView(cookies: List<StoredCookie>) {
  val cm = CookieManager.getInstance()
  cm.setAcceptCookie(true)
  for (c in cookies) {
    if (c.isExpired) continue
    val cleanDomain = c.domain.removePrefix(".")
    if (
      !cleanDomain.equals("muse.ai", ignoreCase = true) &&
        !cleanDomain.endsWith(".muse.ai", ignoreCase = true) &&
        !cleanDomain.endsWith("meta.com", ignoreCase = true) &&
        !cleanDomain.endsWith("metaaivm.com", ignoreCase = true) &&
        !cleanDomain.endsWith("facebook.com", ignoreCase = true) &&
        !cleanDomain.endsWith("instagram.com", ignoreCase = true)
    ) {
      continue
    }
    val hostUrl = "https://$cleanDomain/"
    val path = c.path.ifBlank { "/" }
    val headerValue =
      buildString {
        append(c.name).append('=').append(c.value)
        append("; Path=").append(path)
        // __Host- cookies MUST NOT include a Domain attribute or WebView rejects them
        if (!c.hostOnly && !c.name.startsWith("__Host-")) {
          append("; Domain=").append(c.domain)
        }
        if (c.secure || c.name.startsWith("__Host-") || c.name.startsWith("__Secure-")) {
          append("; Secure")
        }
        if (c.httpOnly) {
          append("; HttpOnly")
        }
      }
    cm.setCookie(hostUrl, headerValue)
  }
  cm.flush()
}

@Composable
fun MuseVoiceAudioController(voiceCall: VoiceCallUiState) {
  val context = LocalContext.current
  val isInCall = voiceCall.phase == VoiceCallPhase.PREPARING || voiceCall.phase == VoiceCallPhase.ACTIVE

  DisposableEffect(isInCall) {
    if (!isInCall) {
      onDispose {}
    } else {
      val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      val prevMode = audioManager.mode
      val prevMute = audioManager.isMicrophoneMute
      @Suppress("DEPRECATION")
      val prevSpeaker = audioManager.isSpeakerphoneOn

      audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
      applySpeakerRoute(audioManager, speakerOn = true)
      audioManager.isMicrophoneMute = false

      onDispose {
        audioManager.isMicrophoneMute = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          runCatching { audioManager.clearCommunicationDevice() }
        }
        @Suppress("DEPRECATION")
        runCatching { audioManager.isSpeakerphoneOn = prevSpeaker }
        audioManager.mode = prevMode
        audioManager.isMicrophoneMute = prevMute
      }
    }
  }

  LaunchedEffect(isInCall, voiceCall.isMicMuted, voiceCall.isSpeakerOn) {
    if (!isInCall) return@LaunchedEffect
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    audioManager.isMicrophoneMute = voiceCall.isMicMuted
    applySpeakerRoute(audioManager, speakerOn = voiceCall.isSpeakerOn)
  }
}

private fun applySpeakerRoute(audioManager: AudioManager, speakerOn: Boolean) {
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    val targetType =
      if (speakerOn) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
      else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
    val device = audioManager.availableCommunicationDevices.firstOrNull { it.type == targetType }
    if (device != null) {
      runCatching { audioManager.setCommunicationDevice(device) }
    } else if (!speakerOn) {
      runCatching { audioManager.clearCommunicationDevice() }
    }
  }
  @Suppress("DEPRECATION")
  runCatching {
    audioManager.isSpeakerphoneOn = speakerOn
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MuseVoiceWebEngine(
  targetUrl: String,
  cookies: List<StoredCookie>,
  isMicMuted: Boolean,
  onWebVoiceStateChanged: (Boolean, String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val currentCallback by rememberUpdatedState(onWebVoiceStateChanged)

  val webView =
    remember(context) {
      syncCookiesToWebView(cookies)
      WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.userAgentString = VOICE_ANDROID_CHROME_UA
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        addJavascriptInterface(
          object {
            @JavascriptInterface
            fun onVoiceState(ready: Boolean, status: String) {
              post {
                currentCallback(ready, status)
              }
            }
          },
          "MuseVoiceBridge",
        )

        webChromeClient =
          object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
              val audioResources =
                request.resources.filter { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }.toTypedArray()
              if (audioResources.isNotEmpty()) {
                request.grant(audioResources)
              } else {
                request.deny()
              }
            }
          }

        webViewClient =
          object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
              super.onPageFinished(view, url)
              view?.evaluateJavascript(VOICE_HOOK_JS, null)
              view?.evaluateJavascript("window.__museMuted = $isMicMuted;", null)
            }
          }
      }
    }

  LaunchedEffect(targetUrl) {
    syncCookiesToWebView(cookies)
    if (webView.url != targetUrl) {
      webView.loadUrl(targetUrl)
    }
  }

  LaunchedEffect(isMicMuted) {
    webView.evaluateJavascript("window.__museSetMuted && window.__museSetMuted($isMicMuted);", null)
  }

  DisposableEffect(webView) {
    onDispose {
      runCatching {
        webView.evaluateJavascript("window.__museEndCall && window.__museEndCall();", null)
        webView.stopLoading()
        webView.loadUrl("about:blank")
        webView.destroy()
      }
    }
  }

  // Keep WebView attached at 1dp so Chromium sustains active WebAudio/mic timers during the voice call
  AndroidView(
    factory = { webView },
    modifier = modifier.size(1.dp).alpha(0.01f),
  )
}

@Composable
fun MuseFloatingAvatarCard(
  voiceCall: VoiceCallUiState,
  agentName: String,
  onToggleSpeaker: () -> Unit,
  onToggleMute: () -> Unit,
  onEndCall: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val infiniteTransition = rememberInfiniteTransition(label = "avatarPulse")
  val pulseScale by
    infiniteTransition.animateFloat(
      initialValue = 1.0f,
      targetValue = 1.035f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 1200),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "avatarScale",
    )

  if (!voiceCall.avatarPresentationEnabled && voiceCall.phase != VoiceCallPhase.ERROR) {
    // Compact floating voice bar when avatar presentation is disabled by server
    VoiceControlsPill(
      voiceCall = voiceCall,
      onToggleSpeaker = onToggleSpeaker,
      onToggleMute = onToggleMute,
      onEndCall = onEndCall,
      modifier = modifier,
    )
    return
  }

  Surface(
    shape = RoundedCornerShape(26.dp),
    color = Color.White,
    shadowElevation = 10.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    modifier =
      modifier
        .width(184.dp)
        .height(252.dp)
        .testTag("voice_floating_avatar_card"),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      Image(
        painter = painterResource(R.drawable.ic_muse_avatar),
        contentDescription = "${agentName.ifBlank { "Muse" }} live voice avatar",
        contentScale = ContentScale.Crop,
        modifier =
          Modifier
            .fillMaxSize()
            .padding(bottom = 20.dp)
            .clip(RoundedCornerShape(24.dp))
            .graphicsLayer {
              val s =
                if (voiceCall.phase == VoiceCallPhase.ACTIVE && !voiceCall.isMicMuted) pulseScale
                else 1.0f
              scaleX = s
              scaleY = s
            },
      )

      // Top status badge
      Surface(
        shape = RoundedCornerShape(12.dp),
        color =
          when (voiceCall.phase) {
            VoiceCallPhase.ERROR -> MaterialTheme.colorScheme.errorContainer
            VoiceCallPhase.PREPARING -> Color.White.copy(alpha = 0.92f)
            VoiceCallPhase.ACTIVE -> Color.White.copy(alpha = 0.92f)
            VoiceCallPhase.IDLE -> Color.White.copy(alpha = 0.92f)
          },
        shadowElevation = 2.dp,
        modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp, start = 10.dp, end = 10.dp),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (voiceCall.phase == VoiceCallPhase.PREPARING) {
            CircularProgressIndicator(modifier = Modifier.size(10.dp), strokeWidth = 1.5.dp)
          } else {
            Surface(
              shape = CircleShape,
              color =
                when {
                  voiceCall.phase == VoiceCallPhase.ERROR -> MaterialTheme.colorScheme.error
                  voiceCall.isMicMuted -> Color(0xFFF59E0B)
                  voiceCall.webSessionReady -> Color(0xFF10B981)
                  else -> MaterialTheme.colorScheme.primary
                },
              modifier = Modifier.size(7.dp),
            ) {}
          }
          Text(
            text =
              when (voiceCall.phase) {
                VoiceCallPhase.ERROR -> "Call error"
                VoiceCallPhase.PREPARING -> "Connecting…"
                else -> voiceCall.statusText.ifBlank { agentName.ifBlank { "Muse" } }
              },
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color =
              if (voiceCall.phase == VoiceCallPhase.ERROR) MaterialTheme.colorScheme.onErrorContainer
              else Color(0xFF111827),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      if (voiceCall.phase == VoiceCallPhase.ERROR && !voiceCall.errorMessage.isNullOrBlank()) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.95f),
          modifier =
            Modifier
              .align(Alignment.Center)
              .padding(horizontal = 12.dp),
        ) {
          Text(
            text = voiceCall.errorMessage,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(8.dp),
          )
        }
      }

      // Floating bottom white control pill matching Muse official call window
      VoiceControlsPill(
        voiceCall = voiceCall,
        onToggleSpeaker = onToggleSpeaker,
        onToggleMute = onToggleMute,
        onEndCall = onEndCall,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
      )
    }
  }
}

@Composable
private fun VoiceControlsPill(
  voiceCall: VoiceCallUiState,
  onToggleSpeaker: () -> Unit,
  onToggleMute: () -> Unit,
  onEndCall: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(28.dp),
    color = Color.White,
    shadowElevation = 6.dp,
    border = BorderStroke(0.5.dp, Color(0xFFE5E7EB)),
    modifier = modifier,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      IconButton(
        onClick = onToggleSpeaker,
        modifier = Modifier.size(48.dp).testTag("voice_speaker_button"),
      ) {
        Icon(
          imageVector =
            if (voiceCall.isSpeakerOn) Icons.AutoMirrored.Rounded.VolumeUp
            else Icons.AutoMirrored.Rounded.VolumeOff,
          contentDescription = stringResource(R.string.cd_voice_speaker),
          tint = if (voiceCall.isSpeakerOn) Color(0xFF111827) else Color(0xFF9CA3AF),
          modifier = Modifier.size(21.dp),
        )
      }

      IconButton(
        onClick = onToggleMute,
        modifier = Modifier.size(48.dp).testTag("voice_mute_button"),
      ) {
        Icon(
          imageVector =
            if (voiceCall.isMicMuted) Icons.Rounded.MicOff
            else Icons.Rounded.Mic,
          contentDescription = stringResource(R.string.cd_voice_mute),
          tint = if (voiceCall.isMicMuted) Color(0xFFD97706) else Color(0xFF111827),
          modifier = Modifier.size(21.dp),
        )
      }

      IconButton(
        onClick = onEndCall,
        modifier = Modifier.size(48.dp).testTag("voice_end_call_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.CallEnd,
          contentDescription = stringResource(R.string.cd_voice_end_call),
          tint = Color(0xFFD93025),
          modifier = Modifier.size(22.dp),
        )
      }
    }
  }
}
