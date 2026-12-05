package com.example.network.hatch

import com.example.network.HttpInspectorEntry
import com.example.network.HttpInspectorStore
import com.example.network.InspectorHeader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

class HatchGatewayException(
  val status: Int,
  message: String,
) : RuntimeException(message)

/**
 * Authenticated WebSocket + Noise_XX_25519_AESGCM_SHA256 transport to the user's personal
 * Hatch VM daemon/sentinel via wss://hatch.metaaivm.com/v1/noise.
 */
class HatchGatewayClient(
  private val okHttpClient: OkHttpClient,
  private val bootstrapService: HatchBootstrap,
  private val inspectorStore: HttpInspectorStore,
  private val json: Json,
) {
  private val connectMutex = Mutex()
  private val sendMutex = Mutex()
  private val subscribeMutex = Mutex()
  private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val _chatEvents = MutableSharedFlow<JsonObject>(extraBufferCapacity = 128)
  val chatEvents: SharedFlow<JsonObject> = _chatEvents.asSharedFlow()

  private val _isConnectedFlow = MutableStateFlow(false)
  val isConnectedFlow: StateFlow<Boolean> = _isConnectedFlow.asStateFlow()

  @Volatile
  var onSessionReconnected: (suspend (ActiveTunnelSession) -> Unit)? = null

  @Volatile
  private var activeSession: ActiveTunnelSession? = null

  val currentVmId: String?
    get() = activeSession?.bootstrap?.vmId

  val isConnected: Boolean
    get() = activeSession?.isAlive == true

  suspend fun ensureConnected(forceReconnect: Boolean = false): ActiveTunnelSession {
    val existing = activeSession
    if (!forceReconnect && existing != null && existing.isAlive) {
      return existing
    }
    var createdFresh: ActiveTunnelSession? = null
    val resolved =
      connectMutex.withLock {
        val doubleCheck = activeSession
        if (!forceReconnect && doubleCheck != null && doubleCheck.isAlive) {
          return@withLock doubleCheck
        }
        doubleCheck?.close("reconnecting")
        activeSession = null
        _isConnectedFlow.value = false
        val fresh = openTunnelWithWakeRetry(bypassCache = forceReconnect)
        activeSession = fresh
        _isConnectedFlow.value = true
        createdFresh = fresh
        fresh
      }
    if (createdFresh != null) {
      // Trigger async setup probe without blocking first RPCs
      probeScope.launch { bootstrapService.runInitialSetupProbeIfNeeded() }
      runCatching { onSessionReconnected?.invoke(resolved) }
    }
    return resolved
  }

  private suspend fun invalidateSession(failedSession: ActiveTunnelSession?, reason: String) {
    if (failedSession == null) return
    connectMutex.withLock {
      if (activeSession === failedSession) {
        failedSession.close(reason)
        activeSession = null
        _isConnectedFlow.value = false
      } else {
        failedSession.close(reason)
      }
    }
  }

  /**
   * Opens and maintains a persistent POST /chat/subscribe stream on the active Noise tunnel.
   * Hatch VM requires an active chat.subscribe stream before /api/nodes/register succeeds.
   */
  suspend fun ensureSubscribed(afterChatEventSeq: Long = 0L) {
    val session = ensureConnected()
    if (session.hasActiveSubscription) return

    subscribeMutex.withLock {
      val current = ensureConnected()
      if (current.hasActiveSubscription) return@withLock

      val readySignal = CompletableDeferred<Unit>()
      val subBody =
        """{"after_stream_seq":0,"after_chat_event_seq":$afterChatEventSeq,"capabilities":["chat_cancel","delta_stream","custom_reactions","custom_reactions_facebook_thumbs_up_v1"]}"""

      val job =
        current.scope.launch {
          val payloadBytes = subBody.toByteArray(Charsets.UTF_8)
          val headers =
            listOf(
              WireCodec.WireHeader("x-request-id", UUID.randomUUID().toString()),
              WireCodec.WireHeader("x-app-id", "hatch-web"),
              WireCodec.WireHeader("Accept-Language", current.bootstrap.locale),
              WireCodec.WireHeader("content-type", "application/json"),
            )

          val opened =
            runCatching {
              current.openStream("POST", "/chat/subscribe", headers, payloadBytes, WireCodec.SERVICE_DAEMON)
            }.getOrElse { err ->
              if (!readySignal.isCompleted) readySignal.completeExceptionally(err)
              return@launch
            }

          val (streamId, channel) = opened
          current.hasActiveSubscription = true
          // Mark ready as soon as stream frame is dispatched on the wire; also wait briefly below for 200 ack if sent immediately.
          val lineBuffer = StringBuilder()

          inspectorStore.record { seq ->
            HttpInspectorEntry(
              sequence = seq,
              method = "RPC SUB",
              url = "wss://hatch.metaaivm.com/vm/${current.bootstrap.vmId}/chat/subscribe",
              host = "hatch.metaaivm.com",
              path = "/chat/subscribe",
              statusCode = 200,
              statusMessage = "Noise Subscribe Open",
              durationMs = 0L,
              requestHeaders = headers.map { InspectorHeader(it.key, it.value) },
              requestBody = subBody,
              responseHeaders = emptyList(),
              responseBody = "Persistent chat.subscribe stream active (streamId=$streamId)",
            )
          }

          if (!readySignal.isCompleted) {
            readySignal.complete(Unit)
          }

          try {
            while (current.isAlive) {
              val frame = channel.receiveCatching().getOrNull() ?: break
              var endBody = false
              when (val k = frame.kind) {
                is WireCodec.ServiceFrameKind.Response -> {
                  if (k.response.status >= 400) {
                    val errText = k.response.body.toString(Charsets.UTF_8)
                    inspectorStore.record { seq ->
                      HttpInspectorEntry(
                        sequence = seq,
                        method = "RPC SUB",
                        url = "wss://hatch.metaaivm.com/vm/${current.bootstrap.vmId}/chat/subscribe",
                        host = "hatch.metaaivm.com",
                        path = "/chat/subscribe",
                        statusCode = k.response.status,
                        statusMessage = "Noise Subscribe ${k.response.status}",
                        durationMs = 0L,
                        requestHeaders = headers.map { InspectorHeader(it.key, it.value) },
                        requestBody = subBody,
                        responseHeaders = emptyList(),
                        responseBody = errText.take(2_000),
                        errorMessage = "RPC HTTP ${k.response.status}",
                      )
                    }
                    break
                  }
                  if (k.response.body.isNotEmpty()) {
                    lineBuffer.append(k.response.body.toString(Charsets.UTF_8))
                  }
                  endBody = k.response.endBody
                }
                is WireCodec.ServiceFrameKind.BodyChunk -> {
                  if (k.data.isNotEmpty()) {
                    lineBuffer.append(k.data.toString(Charsets.UTF_8))
                  }
                  endBody = k.endBody
                }
                is WireCodec.ServiceFrameKind.Reset -> break
                WireCodec.ServiceFrameKind.Unknown -> Unit
              }

              while (true) {
                val newlineIdx = lineBuffer.indexOf("\n")
                if (newlineIdx < 0) break
                val line = lineBuffer.substring(0, newlineIdx).trim()
                lineBuffer.delete(0, newlineIdx + 1)
                if (line.isNotEmpty()) {
                  val obj = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull()
                  if (obj != null) _chatEvents.tryEmit(obj)
                }
              }

              if (endBody) {
                val trailing = lineBuffer.toString().trim()
                if (trailing.isNotEmpty()) {
                  val obj = runCatching { json.parseToJsonElement(trailing).jsonObject }.getOrNull()
                  if (obj != null) _chatEvents.tryEmit(obj)
                }
                break
              }
            }
          } finally {
            current.hasActiveSubscription = false
            current.removeStream(streamId)
          }
        }

      current.subscriptionJob = job
      withTimeoutOrNull(3_000L) {
        readySignal.await()
      }
      // Brief grace window so the server processes chat.subscribe before node.register arrives
      delay(60L)
    }
  }

  fun close(clearBootstrapCache: Boolean = false) {
    activeSession?.close("client_closed")
    activeSession = null
    _isConnectedFlow.value = false
    if (clearBootstrapCache) {
      bootstrapService.clearCache()
    }
  }

  private suspend fun openTunnelWithWakeRetry(bypassCache: Boolean = false): ActiveTunnelSession {
    var bootstrap = bootstrapService.bootstrap(wakeFirst = true, bypassCache = bypassCache)
    val retryDelaysMs = listOf(1_500L, 3_000L, 4_500L)
    var lastError: Throwable? = null
    var refreshedBootstrap = bypassCache

    for (attempt in 0..retryDelaysMs.size) {
      try {
        // Fresh request_id on every WS attempt
        return openSingleHandshake(bootstrap)
      } catch (e: UpgradeRetryableException) {
        lastError = e
        if ((e.httpStatus == 401 || e.httpStatus == 403) && !refreshedBootstrap) {
          refreshedBootstrap = true
          bootstrap = bootstrapService.bootstrap(wakeFirst = true, bypassCache = true)
          continue
        }
        if (e.httpStatus == 401 || e.httpStatus == 403) {
          break
        }
        if (attempt < retryDelaysMs.size) {
          bootstrapService.wakeVm(
            bootstrap.vmId,
            bootstrap.accessToken,
            retryCount = attempt + 1,
            wakeTrigger = "resume",
          )
          delay(retryDelaysMs[attempt])
        }
      }
    }

    throw HatchGatewayException(
      502,
      lastError?.message ?: "Personal VM is waking up or unavailable. Try again in a moment.",
    )
  }

  private class UpgradeRetryableException(val httpStatus: Int, message: String) :
    RuntimeException(message)

  private suspend fun openSingleHandshake(bootstrap: HatchVmBootstrap): ActiveTunnelSession {
    val wsUrl = bootstrap.websocketUrl()
    val request =
      Request.Builder()
        .url(wsUrl)
        .header("Origin", "https://muse.ai")
        .header("User-Agent", USER_AGENT)
        .build()

    val openDeferred = CompletableDeferred<Unit>()
    val msg2Deferred = CompletableDeferred<ByteArray>()
    val noise = NoiseXXInitiator()
    val reassembler = WireCodec.NoiseReassembler()
    val streams = ConcurrentHashMap<Long, Channel<WireCodec.DecodedServiceFrame>>()

    var sessionHolder: ActiveTunnelSession? = null

    val listener =
      object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
          val m1 = noise.writeMessage1()
          webSocket.send(m1.toByteString())
          openDeferred.complete(Unit)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
          val raw = bytes.toByteArray()
          if (!msg2Deferred.isCompleted) {
            msg2Deferred.complete(raw)
            return
          }
          val session = sessionHolder ?: return
          session.onEncryptedFrame(raw)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
          val status = response?.code
          val err =
            if (status in listOf(401, 403, 502, 503, 504)) {
              UpgradeRetryableException(status ?: 502, "Gateway waking or auth refresh needed (HTTP $status)")
            } else {
              IOException(
                "WebSocket error${status?.let { " HTTP $it" } ?: ""}: ${t.message ?: t.javaClass.simpleName}",
                t,
              )
            }
          if (!openDeferred.isCompleted) openDeferred.completeExceptionally(err)
          if (!msg2Deferred.isCompleted) msg2Deferred.completeExceptionally(err)
          sessionHolder?.markDead(err)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
          sessionHolder?.markDead(IOException("Gateway closing ($code: $reason)"))
          webSocket.close(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
          val err = IOException("Gateway socket closed ($code: $reason)")
          if (!openDeferred.isCompleted) openDeferred.completeExceptionally(err)
          if (!msg2Deferred.isCompleted) msg2Deferred.completeExceptionally(err)
          sessionHolder?.markDead(err)
        }
      }

    val ws = okHttpClient.newWebSocket(request, listener)
    try {
      withTimeout(15_000L) {
        openDeferred.await()
        val msg2 = msg2Deferred.await()
        noise.readMessage2(msg2)
        val msg3 = noise.writeMessage3(ByteArray(0))
        if (!ws.send(msg3.toByteString())) {
          throw IOException("Failed sending Noise handshake message 3")
        }
      }
      val (txCipher, rxCipher) = noise.split()
      val session =
        ActiveTunnelSession(
          bootstrap = bootstrap,
          ws = ws,
          txCipher = txCipher,
          rxCipher = rxCipher,
          reassembler = reassembler,
          streams = streams,
          sendMutex = sendMutex,
          onDead = { deadSession ->
            if (activeSession === deadSession) {
              activeSession = null
              _isConnectedFlow.value = false
            }
          },
        )
      sessionHolder = session

      inspectorStore.record { seq ->
        HttpInspectorEntry(
          sequence = seq,
          method = "WSS",
          url = "wss://hatch.metaaivm.com/v1/noise?vm_id=${bootstrap.vmId}",
          host = "hatch.metaaivm.com",
          path = "/v1/noise",
          statusCode = 101,
          statusMessage = "Noise XX Connected",
          durationMs = 0L,
          requestHeaders = listOf(InspectorHeader("x-app-id", "hatch-web")),
          requestBody = "Noise_XX_25519_AESGCM_SHA256 handshake complete",
          responseHeaders = emptyList(),
          responseBody = "vm_id=${bootstrap.vmId} • gateway=${bootstrap.gatewayUrl}",
        )
      }

      return session
    } catch (e: Throwable) {
      ws.cancel()
      throw e
    }
  }

  /**
   * Executes a unary HTTP-over-Noise RPC call against the personal VM and returns raw bytes + headers.
   */
  suspend fun callBytes(
    verb: String,
    path: String,
    bodyJson: String? = null,
    service: Int = WireCodec.SERVICE_DAEMON,
    timeoutMs: Long = 35_000L,
    emptyBody: Boolean = false,
  ): Pair<List<WireCodec.WireHeader>, ByteArray> =
    withContext(Dispatchers.IO) {
      callBytesWithRetry(verb, path, bodyJson, service, timeoutMs, emptyBody, expectBinary = true)
    }

  /**
   * Executes a unary HTTP-over-Noise RPC call against the personal VM and decodes the JSON envelope.
   */
  suspend fun callJson(
    verb: String,
    path: String,
    bodyJson: String? = null,
    service: Int = WireCodec.SERVICE_DAEMON,
    timeoutMs: Long = 35_000L,
    emptyBody: Boolean = false,
  ): JsonElement =
    withContext(Dispatchers.IO) {
      val (_, rawBytes) = callBytesWithRetry(verb, path, bodyJson, service, timeoutMs, emptyBody, expectBinary = false)
      val raw = rawBytes.toString(Charsets.UTF_8)
      if (raw.isBlank()) return@withContext JsonObject(emptyMap())
      val parsed = json.parseToJsonElement(raw)
      if (parsed is JsonObject) {
        val okVal = parsed["ok"]?.let { runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull() }
        if (okVal == false) {
          val errText = parsed["error"]?.toString() ?: raw
          throw HatchGatewayException(-1, "API error on $verb $path: $errText")
        }
        return@withContext parsed["result"] ?: parsed
      }
      parsed
    }

  private suspend fun callBytesWithRetry(
    verb: String,
    path: String,
    bodyJson: String?,
    service: Int,
    timeoutMs: Long,
    emptyBody: Boolean,
    expectBinary: Boolean,
  ): Pair<List<WireCodec.WireHeader>, ByteArray> {
    var lastError: Throwable? = null
    for (attempt in 0..2) {
      var session: ActiveTunnelSession? = null
      try {
        session = ensureConnected(forceReconnect = attempt > 0 && activeSession?.isAlive != true)
        return executeUnaryBytes(session, verb, path, bodyJson, service, timeoutMs, emptyBody, expectBinary)
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (e: HatchBootstrapException) {
        throw e
      } catch (e: HatchGatewayException) {
        // Retry if stream reset happened right as the underlying tunnel died
        if (attempt < 2 && session != null && !session.isAlive) {
          lastError = e
          invalidateSession(session, "retry_after_stream_reset")
          continue
        }
        throw e
      } catch (e: Throwable) {
        lastError = e
        if (attempt < 2) {
          invalidateSession(session, "retry_after_error")
          delay(250L * (attempt + 1))
          continue
        }
        throw HatchGatewayException(-1, e.message ?: e.toString())
      }
    }
    throw HatchGatewayException(-1, lastError?.message ?: "Noise gateway call failed")
  }

  private suspend fun executeUnaryBytes(
    session: ActiveTunnelSession,
    verb: String,
    path: String,
    bodyJson: String?,
    service: Int,
    timeoutMs: Long,
    emptyBody: Boolean,
    expectBinary: Boolean,
  ): Pair<List<WireCodec.WireHeader>, ByteArray> {
    val startNs = System.nanoTime()
    val payloadBytes =
      if (emptyBody || verb.equals("GET", ignoreCase = true) || bodyJson == null) {
        ByteArray(0)
      } else {
        bodyJson.toByteArray(Charsets.UTF_8)
      }

    val headers = mutableListOf(
      WireCodec.WireHeader("x-request-id", UUID.randomUUID().toString()),
      WireCodec.WireHeader("x-app-id", "hatch-web"),
      WireCodec.WireHeader("Accept-Language", session.bootstrap.locale),
    )
    if (payloadBytes.isNotEmpty()) {
      headers.add(WireCodec.WireHeader("content-type", "application/json"))
    }

    val (streamId, channel) = session.openStream(verb, path, headers, payloadBytes, service)
    val bodyOut = ByteArrayOutputStream()
    val respHeaders = mutableListOf<WireCodec.WireHeader>()
    var status = -1
    var done = false

    try {
      withTimeout(timeoutMs) {
        while (!done) {
          val frame = channel.receive()
          when (val k = frame.kind) {
            is WireCodec.ServiceFrameKind.Response -> {
              status = k.response.status
              respHeaders.addAll(k.response.headers)
              if (k.response.body.isNotEmpty()) {
                bodyOut.write(k.response.body)
              }
              done = k.response.endBody
            }
            is WireCodec.ServiceFrameKind.BodyChunk -> {
              if (k.data.isNotEmpty()) {
                bodyOut.write(k.data)
              }
              done = k.endBody
            }
            is WireCodec.ServiceFrameKind.Reset -> {
              throw HatchGatewayException(-1, "Stream reset (${k.code}): ${k.reason}")
            }
            WireCodec.ServiceFrameKind.Unknown -> Unit
          }
        }
      }
    } finally {
      session.removeStream(streamId)
    }

    val durationMs = (System.nanoTime() - startNs) / 1_000_000L
    val rawBytes = bodyOut.toByteArray()
    val contentType =
      respHeaders.firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value.orEmpty()
    val isBinary =
      expectBinary ||
        contentType.startsWith("image/", ignoreCase = true) ||
        contentType.contains("octet-stream", ignoreCase = true)

    val inspectorBody =
      if (isBinary && status in 200..299) {
        "<binary Noise RPC body: ${rawBytes.size} bytes, content-type=$contentType>"
      } else {
        val bodyStr = rawBytes.toString(Charsets.UTF_8)
        if (bodyStr.length > 8_000) bodyStr.take(8_000) + "\n...[truncated]" else bodyStr
      }

    inspectorStore.record { seq ->
      HttpInspectorEntry(
        sequence = seq,
        method = "RPC $verb",
        url = "wss://hatch.metaaivm.com/vm/${session.bootstrap.vmId}$path",
        host = "hatch.metaaivm.com",
        path = path,
        statusCode = if (status >= 0) status else null,
        statusMessage = if (status in 200..299) "Noise OK" else "Noise RPC $status",
        durationMs = durationMs,
        requestHeaders = headers.map { InspectorHeader(it.key, it.value) },
        requestBody = bodyJson,
        responseHeaders = respHeaders.map { InspectorHeader(it.key, it.value) },
        responseBody = inspectorBody,
        errorMessage = if (status !in 200..299) "RPC HTTP $status" else null,
      )
    }

    if (status !in 200..299) {
      val errStr = rawBytes.toString(Charsets.UTF_8)
      throw HatchGatewayException(status, errStr.take(400).ifBlank { "RPC failed with HTTP $status" })
    }
    return respHeaders to rawBytes
  }

  /**
   * Opens a long-lived or streaming NDJSON endpoint (e.g., /chat/subscribe or /chat/stream) over Noise.
   */
  fun subscribeNdjson(
    verb: String,
    path: String,
    bodyJson: String,
    service: Int = WireCodec.SERVICE_DAEMON,
  ): Flow<JsonObject> = flow {
    val session = ensureConnected()
    val payloadBytes = bodyJson.toByteArray(Charsets.UTF_8)
    val headers = listOf(
      WireCodec.WireHeader("x-request-id", UUID.randomUUID().toString()),
      WireCodec.WireHeader("x-app-id", "hatch-web"),
      WireCodec.WireHeader("Accept-Language", session.bootstrap.locale),
      WireCodec.WireHeader("content-type", "application/json"),
    )

    val (streamId, channel) = session.openStream(verb, path, headers, payloadBytes, service)
    val lineBuffer = StringBuilder()

    try {
      while (true) {
        val frame = channel.receiveCatching().getOrNull() ?: break
        var endBody = false
        when (val k = frame.kind) {
          is WireCodec.ServiceFrameKind.Response -> {
            if (k.response.status >= 400) {
              val errText = k.response.body.toString(Charsets.UTF_8)
              throw HatchGatewayException(k.response.status, errText.take(300))
            }
            if (k.response.body.isNotEmpty()) {
              lineBuffer.append(k.response.body.toString(Charsets.UTF_8))
            }
            endBody = k.response.endBody
          }
          is WireCodec.ServiceFrameKind.BodyChunk -> {
            if (k.data.isNotEmpty()) {
              lineBuffer.append(k.data.toString(Charsets.UTF_8))
            }
            endBody = k.endBody
          }
          is WireCodec.ServiceFrameKind.Reset -> {
            throw HatchGatewayException(-1, "Subscription reset (${k.code}): ${k.reason}")
          }
          WireCodec.ServiceFrameKind.Unknown -> Unit
        }

        while (true) {
          val newlineIdx = lineBuffer.indexOf("\n")
          if (newlineIdx < 0) break
          val line = lineBuffer.substring(0, newlineIdx).trim()
          lineBuffer.delete(0, newlineIdx + 1)
          if (line.isNotEmpty()) {
            val obj = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull()
            if (obj != null) emit(obj)
          }
        }

        if (endBody) {
          val trailing = lineBuffer.toString().trim()
          if (trailing.isNotEmpty()) {
            val obj = runCatching { json.parseToJsonElement(trailing).jsonObject }.getOrNull()
            if (obj != null) emit(obj)
          }
          break
        }
      }
    } finally {
      session.removeStream(streamId)
    }
  }

  class ActiveTunnelSession(
    val bootstrap: HatchVmBootstrap,
    private val ws: WebSocket,
    private val txCipher: NoiseCipherState,
    private val rxCipher: NoiseCipherState,
    private val reassembler: WireCodec.NoiseReassembler,
    private val streams: ConcurrentHashMap<Long, Channel<WireCodec.DecodedServiceFrame>>,
    private val sendMutex: Mutex,
    private val onDead: (ActiveTunnelSession) -> Unit = {},
  ) {
    private val nextStreamId = AtomicLong(1L)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var subscriptionJob: Job? = null

    @Volatile
    var hasActiveSubscription: Boolean = false

    @Volatile
    var isAlive: Boolean = true
      private set

    suspend fun openStream(
      verb: String,
      path: String,
      headers: List<WireCodec.WireHeader>,
      body: ByteArray,
      service: Int,
    ): Pair<Long, Channel<WireCodec.DecodedServiceFrame>> {
      check(isAlive) { "Noise gateway tunnel is closed" }
      val streamId = nextStreamId.getAndIncrement()
      val channel = Channel<WireCodec.DecodedServiceFrame>(Channel.UNLIMITED)
      streams[streamId] = channel

      val appReq =
        WireCodec.ApplicationRequest(
          verb = verb.uppercase(),
          path = path,
          headers = headers,
          body = body,
          endBody = true,
        )
      val serviceFrameBytes = WireCodec.encodeServiceFrameRequest(streamId, appReq)
      val envelopeBytes = WireCodec.encodeServiceRequest(service, serviceFrameBytes)
      val chunks = WireCodec.splitNoisePayload(envelopeBytes)

      try {
        sendMutex.withLock {
          if (!isAlive) throw IOException("Noise gateway tunnel closed while queuing frame")
          for (chunk in chunks) {
            val encrypted = txCipher.encryptWithAd(ByteArray(0), chunk)
            if (!ws.send(encrypted.toByteString())) {
              val err = IOException("Failed sending encrypted Noise frame")
              markDead(err)
              throw err
            }
          }
        }
      } catch (e: Throwable) {
        streams.remove(streamId)?.close(e)
        throw e
      }

      return streamId to channel
    }

    fun removeStream(streamId: Long) {
      streams.remove(streamId)?.close()
    }

    fun onEncryptedFrame(ciphertext: ByteArray) {
      val plaintext =
        try {
          rxCipher.decryptWithAd(ByteArray(0), ciphertext)
        } catch (e: GeneralSecurityException) {
          markDead(e)
          return
        } catch (e: Throwable) {
          markDead(e)
          return
        }

      // Safely ignore empty/keepalive/unknown control frames without tearing down a healthy cipher session
      runCatching {
        val assembled = reassembler.feed(plaintext) ?: return
        val serviceFrameBytes = WireCodec.decodeServiceResponsePayloadOrNull(assembled) ?: return
        val decoded = WireCodec.decodeServiceFrame(serviceFrameBytes)
        streams[decoded.streamId]?.trySend(decoded)
      }
    }

    fun markDead(cause: Throwable?) {
      if (!isAlive) return
      isAlive = false
      hasActiveSubscription = false
      subscriptionJob?.cancel()
      scope.cancel()
      onDead(this)
      val err = cause ?: IOException("Gateway tunnel closed")
      streams.values.forEach { it.close(err) }
      streams.clear()
    }

    fun close(reason: String) {
      markDead(IOException("Closed: $reason"))
      runCatching { ws.close(1000, reason) }
    }
  }

  companion object {
    private const val USER_AGENT =
      "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
  }
}
