package com.example.ui.workspace

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.view.ViewGroup
import android.webkit.ConsoleMessage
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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import org.json.JSONObject

private const val VOICE_ANDROID_CHROME_UA =
  "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

private const val VOICE_HOOK_JS = """
(function() {
  window.__museAudioTracks = window.__museAudioTracks || [];
  window.__museMuted = !!window.__museMuted;
  window.__museCallClicked = window.__museCallClicked || false;
  window.__museVoiceLive = window.__museVoiceLive || false;

  function notifyState(ready, status) {
    if (ready) window.__museVoiceLive = true;
    try {
      if (window.MuseVoiceBridge && window.MuseVoiceBridge.onVoiceState) {
        window.MuseVoiceBridge.onVoiceState(!!ready, String(status || ''));
      }
    } catch (e) {}
  }

  function notifyError(msg) {
    try {
      if (window.MuseVoiceBridge && window.MuseVoiceBridge.onVoiceError) {
        window.MuseVoiceBridge.onVoiceError(String(msg || 'Voice error'));
      }
    } catch (e) {}
  }

  if (!window.__museVoiceHooked) {
    window.__museVoiceHooked = true;

    if (navigator.mediaDevices && navigator.mediaDevices.getUserMedia) {
      const origGetUserMedia = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);
      navigator.mediaDevices.getUserMedia = async function(constraints) {
        try {
          const stream = await origGetUserMedia(constraints);
          try {
            stream.getAudioTracks().forEach(function(track) {
              window.__museAudioTracks.push(track);
              track.enabled = !window.__museMuted;
            });
            notifyState(true, window.__museMuted ? 'Mic muted' : 'Live');
          } catch (inner) {}
          return stream;
        } catch (err) {
          notifyError('Mic access failed: ' + (err && err.message ? err.message : String(err)));
          throw err;
        }
      };
    }

    if (window.RTCPeerConnection) {
      const OrigRTC = window.RTCPeerConnection;
      const WrappedRTC = function(...args) {
        const pc = new OrigRTC(...args);
        try {
          const onState = function() {
            const st = pc.connectionState || pc.iceConnectionState || '';
            if (st === 'connected' || st === 'completed') {
              notifyState(true, window.__museMuted ? 'Mic muted' : 'Live');
            } else if (st === 'failed') {
              notifyError('WebRTC connection failed. Open Web View to retry.');
            }
          };
          pc.addEventListener('connectionstatechange', onState);
          pc.addEventListener('iceconnectionstatechange', onState);
        } catch (e) {}
        return pc;
      };
      WrappedRTC.prototype = OrigRTC.prototype;
      Object.setPrototypeOf(WrappedRTC, OrigRTC);
      window.RTCPeerConnection = WrappedRTC;
    }

    window.__museSetMuted = function(muted) {
      window.__museMuted = !!muted;
      (window.__museAudioTracks || []).forEach(function(t) {
        try { t.enabled = !window.__museMuted; } catch (e) {}
      });
      const muteBtns = Array.from(document.querySelectorAll('button,[role="button"]')).filter(function(el) {
        const lbl = ((el.getAttribute('aria-label') || '') + ' ' + (el.innerText || '')).toLowerCase();
        return lbl.includes('mute') || lbl.includes('unmute');
      });
      muteBtns.forEach(function(btn) {
        const lbl = (btn.getAttribute('aria-label') || btn.innerText || '').toLowerCase();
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
      window.__museVoiceLive = false;
      window.__museCallClicked = false;
    };

    window.__museTryStartCall = function() {
      if (window.__museVoiceLive || window.__museAudioTracks.length > 0) {
        notifyState(true, window.__museMuted ? 'Mic muted' : 'Live');
        return true;
      }

      const href = (window.location && window.location.href || '').toLowerCase();
      if (href.includes('/oidc/logged-out') || href.includes('/login')) {
        notifyError('Session logged out in web view. Sign in again.');
        return true;
      }
      if (href.includes('/access')) {
        notifyError('Muse access waitlist/geo-gate detected.');
        return true;
      }

      const agent = (window.__museAgentName || 'muse').toLowerCase().trim();
      const candidates = Array.from(document.querySelectorAll('button,[role="button"],a'));
      const talkBtn = candidates.find(function(el) {
        if (el.disabled || el.getAttribute('aria-disabled') === 'true') return false;
        const rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
        if (rect && rect.width === 0 && rect.height === 0) return false;
        const aria = (el.getAttribute('aria-label') || '').toLowerCase();
        const title = (el.getAttribute('title') || '').toLowerCase();
        const testId = (el.getAttribute('data-testid') || '').toLowerCase();
        const text = (el.innerText || '').toLowerCase();
        const combined = (aria + ' ' + title + ' ' + testId + ' ' + text).replace(/\s+/g, ' ').trim();
        if (!combined) return false;
        if (combined.includes('mute') || combined.includes('end call') || combined.includes('hang up') ||
            combined.includes('send') || combined.includes('attach') || combined.includes('upload') ||
            combined.includes('voice note') || combined.includes('dictation')) {
          return false;
        }
        return combined.includes('talk to ' + agent) ||
               combined.includes('call ' + agent) ||
               combined.includes('talk to muse') ||
               combined.includes('start voice') ||
               combined.includes('voice call') ||
               combined.includes('live conversation') ||
               combined.includes('live voice') ||
               combined.includes('audio call') ||
               combined.includes('start call') ||
               testId.includes('voice') ||
               testId.includes('call') ||
               aria === 'voice' ||
               aria === 'call' ||
               aria === 'talk';
      });

      if (talkBtn && !window.__museCallClicked) {
        window.__museCallClicked = true;
        try { talkBtn.click(); } catch (e) {}
        notifyState(false, 'Starting live audio…');
        return true;
      }
      return false;
    };

    try {
      if (document.body && window.MutationObserver) {
        const obs = new MutationObserver(function() {
          if (!window.__museCallClicked && !window.__museVoiceLive) {
            window.__museTryStartCall();
          }
        });
        obs.observe(document.body, { childList: true, subtree: true });
      }
    } catch (e) {}

    let attempts = 0;
    const pollTimer = setInterval(function() {
      attempts++;
      const handled = window.__museTryStartCall();
      if (window.__museVoiceLive || (handled && window.__museAudioTracks.length > 0) || attempts >= 30) {
        clearInterval(pollTimer);
      }
    }, 700);
  }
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

      val focusListener = AudioManager.OnAudioFocusChangeListener { }
      val focusRequest: AudioFocusRequest? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          val attrs =
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
              .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
              .build()
          AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        } else {
          null
        }

      runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
          audioManager.requestAudioFocus(focusRequest)
        } else {
          @Suppress("DEPRECATION")
          audioManager.requestAudioFocus(
            focusListener,
            AudioManager.STREAM_VOICE_CALL,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
          )
        }
      }

      audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
      applySpeakerRoute(audioManager, speakerOn = true)
      audioManager.isMicrophoneMute = false

      onDispose {
        runCatching {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest)
          } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
          }
        }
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
  agentName: String,
  cookies: List<StoredCookie>,
  isMicMuted: Boolean,
  isInteractive: Boolean,
  onWebVoiceStateChanged: (Boolean, String) -> Unit,
  onWebVoiceError: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val currentCallback by rememberUpdatedState(onWebVoiceStateChanged)
  val currentErrorCallback by rememberUpdatedState(onWebVoiceError)
  val currentAgentName by rememberUpdatedState(agentName)

  val webView =
    remember(context) {
      syncCookiesToWebView(cookies)
      WebView(context).apply {
        layoutParams =
          ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
          )
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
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

            @JavascriptInterface
            fun onVoiceError(message: String) {
              post {
                currentErrorCallback(message)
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

            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
              return super.onConsoleMessage(consoleMessage)
            }
          }

        webViewClient =
          object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
              super.onPageFinished(view, url)
              val cleanUrl = url.orEmpty().lowercase()
              when {
                cleanUrl.contains("/oidc/logged-out") ->
                  currentErrorCallback("Muse session logged out in web view. Sign in again.")
                cleanUrl.contains("/access") ->
                  currentErrorCallback("Muse access waitlist or geo-gate active in web view.")
                else -> {
                  val quotedAgent = JSONObject.quote(currentAgentName.ifBlank { "Muse" })
                  view?.evaluateJavascript(
                    "window.__museAgentName = $quotedAgent; window.__museMuted = $isMicMuted;",
                    null,
                  )
                  view?.evaluateJavascript(VOICE_HOOK_JS, null)
                }
              }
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

  LaunchedEffect(isInteractive) {
    webView.isFocusable = isInteractive
    webView.isFocusableInTouchMode = isInteractive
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

  AndroidView(
    factory = { webView },
    update = { view ->
      view.isFocusable = isInteractive
      view.isFocusableInTouchMode = isInteractive
    },
    modifier = modifier,
  )
}

@Composable
fun MuseFloatingAvatarCard(
  voiceCall: VoiceCallUiState,
  agentName: String,
  onToggleSpeaker: () -> Unit,
  onToggleMute: () -> Unit,
  onEndCall: () -> Unit,
  onOpenWebView: () -> Unit = {},
  onRetryCall: () -> Unit = {},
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
      onOpenWebView = onOpenWebView,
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
        .width(212.dp)
        .height(272.dp)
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

      if (!voiceCall.errorMessage.isNullOrBlank()) {
        Column(
          modifier =
            Modifier
              .align(Alignment.Center)
              .padding(horizontal = 10.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color =
              if (voiceCall.phase == VoiceCallPhase.ERROR) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.95f)
              else Color.White.copy(alpha = 0.94f),
          ) {
            Text(
              text = voiceCall.errorMessage,
              style = MaterialTheme.typography.labelSmall,
              color =
                if (voiceCall.phase == VoiceCallPhase.ERROR) MaterialTheme.colorScheme.onErrorContainer
                else Color(0xFF111827),
              maxLines = 3,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.padding(8.dp),
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (voiceCall.phase == VoiceCallPhase.ERROR) {
              FilledTonalButton(
                onClick = onRetryCall,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp).testTag("voice_retry_button"),
              ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text("Retry", style = MaterialTheme.typography.labelSmall)
              }
            } else {
              FilledTonalButton(
                onClick = onOpenWebView,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp).testTag("voice_open_web_button"),
              ) {
                Icon(Icons.Rounded.OpenInFull, contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text("Open Web", style = MaterialTheme.typography.labelSmall)
              }
            }
          }
        }
      }

      // Floating bottom white control pill matching Muse official call window
      VoiceControlsPill(
        voiceCall = voiceCall,
        onToggleSpeaker = onToggleSpeaker,
        onToggleMute = onToggleMute,
        onEndCall = onEndCall,
        onOpenWebView = onOpenWebView,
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
  onOpenWebView: () -> Unit = {},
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
      modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(0.dp),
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
          modifier = Modifier.size(20.dp),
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
          modifier = Modifier.size(20.dp),
        )
      }

      if (voiceCall.phase == VoiceCallPhase.ACTIVE) {
        IconButton(
          onClick = onOpenWebView,
          modifier = Modifier.size(48.dp).testTag("voice_expand_web_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.OpenInFull,
            contentDescription = "Open interactive voice view",
            tint = Color(0xFF374151),
            modifier = Modifier.size(18.dp),
          )
        }
      }

      IconButton(
        onClick = onEndCall,
        modifier = Modifier.size(48.dp).testTag("voice_end_call_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.CallEnd,
          contentDescription = stringResource(R.string.cd_voice_end_call),
          tint = Color(0xFFD93025),
          modifier = Modifier.size(21.dp),
        )
      }
    }
  }
}
