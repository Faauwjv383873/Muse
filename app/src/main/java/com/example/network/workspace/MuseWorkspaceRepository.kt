package com.example.network.workspace

import android.content.Context
import android.net.Uri
import android.util.Base64
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.example.network.MuseAuthRepository
import com.example.network.StoredCookie
import com.example.network.hatch.HatchBootstrap
import com.example.network.hatch.HatchGatewayClient
import com.example.network.hatch.HatchGatewayException
import java.io.IOException
import java.net.URLEncoder
import java.util.Collections
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer

sealed interface ChatStreamUpdate {
  data class DeltaText(val delta: String) : ChatStreamUpdate

  data class StatusUpdate(val text: String) : ChatStreamUpdate

  data class FinalReply(val message: ChatMessageItem) : ChatStreamUpdate
}

/**
 * Production Muse workspace repository talking to the user's personal Hatch VM over
 * encrypted Noise XX WebSocket RPCs. Zero mock/dummy data.
 */
class MuseWorkspaceRepository(
  private val authRepository: MuseAuthRepository,
) {
  private val json: Json = authRepository.jsonCodec
  private val bootstrap = HatchBootstrap(authRepository)
  val gateway =
    HatchGatewayClient(
      okHttpClient = authRepository.httpClient,
      bootstrapService = bootstrap,
      inspectorStore = authRepository.inspectorStore,
      json = json,
    )

  @Volatile
  private var registeredSession: HatchGatewayClient.ActiveTunnelSession? = null

  suspend fun connectAndRegister(): String {
    val session = gateway.ensureConnected()
    val vmId = session.bootstrap.vmId
    // Hatch VM strictly requires an active chat.subscribe stream on the Noise tunnel
    // BEFORE /api/nodes/register will be accepted.
    if (!session.hasActiveSubscription) {
      gateway.ensureSubscribed()
    }
    if (registeredSession !== session) {
      val nodeId = authRepository.getOrCreateNodeId()
      val capBody =
        """{"client_id":${q(nodeId)},"platform":"android","display_name":"Muse Auth Android","version":"1.0","capabilities":{"data_sources":{},"device_commands":{},"hatch_app_commands":{},"rendering":{"supported_presentations":["image","file","external_link","internal_link_action_card","space_build_completed","browser_task","option"]}}}"""
      val nodeBody =
        """{"node_id":${q(nodeId)},"display_name":"Muse Auth Android","platform":"android","commands_v2":{"ping":{"description":"Connection liveness check"}}}"""

      runCatching { gateway.callJson("POST", "/client/register-capabilities", capBody) }
      val regOutcome = runCatching { gateway.callJson("POST", "/api/nodes/register", nodeBody) }
      if (regOutcome.isFailure) {
        val msg = regOutcome.exceptionOrNull()?.message.orEmpty()
        if (msg.contains("chat.subscribe", ignoreCase = true) || msg.contains("active stream", ignoreCase = true)) {
          gateway.ensureSubscribed()
          delay(450L)
          runCatching { gateway.callJson("POST", "/api/nodes/register", nodeBody) }
        }
      }
      registeredSession = session
    }
    return vmId
  }

  fun disconnect() {
    registeredSession = null
    gateway.close()
  }

  fun getCookiesSnapshot(): List<StoredCookie> = authRepository.cookieJar.getAllCookiesSnapshot()

  suspend fun prepareVoiceCall(sessionId: String?): VoiceCallPreparation {
    val initialVmId = connectAndRegister()
    return withContext(Dispatchers.IO) {
      val liveSessionVmId = fetchLiveSessionVmId()
      val vmId = liveSessionVmId ?: initialVmId

      val wakeBody =
        MuseJsonParsers.buildVoiceWakeResumePayload(
          vmId = vmId,
          connectAttemptId = UUID.randomUUID().toString(),
          retryCount = 0,
          wakeTrigger = "resume",
        )
      val wakeReq =
        Request.Builder()
          .url("https://muse.ai/api/hatch/vm/wake")
          .post(wakeBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
          .header("Content-Type", "application/json")
          .header("Referer", "https://muse.ai/")
          .build()
      runCatching {
        authRepository.httpClient.newCall(wakeReq).execute().close()
      }

      val avatarEnabled = fetchAvatarPresentationEnabled()
      val idleVideoUrl = fetchAvatarIdleVideoUrl()

      runCatching { authRepository.checkAuthAdmission() }
      runCatching { fetchLiveSessionVmId() }

      val targetUrl =
        if (sessionId.isNullOrBlank()) {
          "https://muse.ai/"
        } else {
          "https://muse.ai/thread/${URLEncoder.encode(sessionId, "UTF-8")}"
        }

      VoiceCallPreparation(
        vmId = vmId,
        avatarPresentationEnabled = avatarEnabled,
        avatarIdleVideoUrl = idleVideoUrl,
        targetUrl = targetUrl,
      )
    }
  }

  suspend fun keepVoiceCallAlive(vmId: String) = withContext(Dispatchers.IO) {
    val wakeBody =
      MuseJsonParsers.buildVoiceWakeResumePayload(
        vmId = vmId,
        connectAttemptId = UUID.randomUUID().toString(),
        retryCount = 0,
        wakeTrigger = "resume",
      )
    val wakeReq =
      Request.Builder()
        .url("https://muse.ai/api/hatch/vm/wake")
        .post(wakeBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
        .header("Content-Type", "application/json")
        .header("Referer", "https://muse.ai/")
        .build()
    runCatching { authRepository.httpClient.newCall(wakeReq).execute().close() }
    runCatching { fetchLiveSessionVmId() }
    runCatching { authRepository.checkAuthAdmission() }
    runCatching { fetchAvatarPresentationEnabled() }
  }

  private fun fetchLiveSessionVmId(): String? {
    val req =
      Request.Builder()
        .url("https://muse.ai/api/session?vm_state=live")
        .get()
        .header("Accept", "application/json")
        .header("Referer", "https://muse.ai/")
        .build()
    return runCatching {
      authRepository.httpClient.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful || raw.isBlank()) return@use null
        val obj = json.parseToJsonElement(raw).jsonObject
        obj.strAny("vm_id", "vmName")
      }
    }.getOrNull()
  }

  private fun fetchAvatarPresentationEnabled(): Boolean {
    val req =
      Request.Builder()
        .url("https://muse.ai/api/hatch/trpc/voice.getAvatarPresentationEnabled")
        .get()
        .header("Accept", "application/json")
        .header("Referer", "https://muse.ai/")
        .build()
    return runCatching {
      authRepository.httpClient.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful || raw.isBlank()) return@use true
        MuseJsonParsers.parseAvatarPresentationEnabled(raw)
      }
    }.getOrDefault(true)
  }

  private fun fetchAvatarIdleVideoUrl(): String? {
    val req =
      Request.Builder()
        .url(
          "https://muse.ai/api/hatch/voice/avatar-idle-video?source_sha1=e1181f07dd0e7f44b51352efa288b0dc7f02511e&active_stem=hatch"
        )
        .get()
        .header("Accept", "application/json")
        .header("Referer", "https://muse.ai/")
        .build()
    return runCatching {
      authRepository.httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@use null
        val raw = resp.body?.string().orEmpty()
        if (raw.isBlank()) return@use null
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
        obj?.strAny("url", "video_url", "videoUrl", "data")
      }
    }.getOrNull()
  }

  suspend fun listSessions(): List<ChatSessionSummary> {
    connectAndRegister()
    val res = gateway.callJson("GET", "/api/session/list")
    return MuseJsonParsers.parseSessions(res)
  }

  suspend fun createSession(title: String? = null): String {
    connectAndRegister()
    val startRes =
      gateway.callJson(
        "POST",
        "/session/start",
        """{"origin":"fresh","lifecycle":"persistent"}""",
      )
    val obj = startRes as? JsonObject
    val sid =
      obj?.get("session_id")?.jsonPrimitive?.contentOrNull
        ?: obj?.get("id")?.jsonPrimitive?.contentOrNull
        ?: throw IllegalStateException("Server did not return session_id from /session/start")
    if (!title.isNullOrBlank()) {
      runCatching {
        renameSession(sid, title.trim())
      }
    }
    return sid
  }

  suspend fun renameSession(sessionId: String, title: String) {
    connectAndRegister()
    gateway.callJson(
      "POST",
      "/session/rename",
      """{"session_id":${q(sessionId)},"title":${q(title)}}""",
    )
  }

  suspend fun setSessionPinned(sessionId: String, pinned: Boolean) {
    connectAndRegister()
    val path = if (pinned) "/session/pin" else "/session/unpin"
    gateway.callJson("POST", path, """{"session_id":${q(sessionId)}}""")
  }

  suspend fun deleteSession(sessionId: String) {
    connectAndRegister()
    gateway.callJson("POST", "/session/delete", """{"session_id":${q(sessionId)}}""")
  }

  suspend fun fetchHistory(sessionId: String? = null, limit: Int = 60): Pair<Long, List<ChatMessageItem>> {
    connectAndRegister()
    val query =
      buildString {
        append("/chat/history?limit=").append(limit)
        if (!sessionId.isNullOrBlank()) {
          append("&session_id=").append(java.net.URLEncoder.encode(sessionId, "UTF-8"))
        }
      }
    val res = gateway.callJson("GET", query)
    return MuseJsonParsers.parseHistoryEvents(res)
  }

  suspend fun searchChats(queryText: String, sessionId: String? = null): List<ChatSessionSummary> {
    connectAndRegister()
    val qEnc = java.net.URLEncoder.encode(queryText, "UTF-8")
    val path =
      if (sessionId.isNullOrBlank()) "/chat/search?query=$qEnc&limit=25"
      else "/chat/search?query=$qEnc&limit=25&session_id=${java.net.URLEncoder.encode(sessionId, "UTF-8")}"
    val res = gateway.callJson("GET", path) as? JsonObject ?: return emptyList()
    val hits = res["hits"]?.jsonArray ?: return emptyList()
    val seen = LinkedHashMap<String, ChatSessionSummary>()
    for (el in hits) {
      val hit = el as? JsonObject ?: continue
      val sess = hit["session"] as? JsonObject ?: continue
      val sid = sess["session_id"]?.jsonPrimitive?.contentOrNull ?: continue
      if (!seen.containsKey(sid)) {
        val snippet = hit["snippet"]?.jsonPrimitive?.contentOrNull?.let(MuseJsonParsers::stripIsolates)
        seen[sid] =
          ChatSessionSummary(
            sessionId = sid,
            title = MuseJsonParsers.stripIsolates(sess["title"]?.jsonPrimitive?.contentOrNull ?: "Matched chat"),
            isThread = true,
            pinned = false,
            archived = false,
            updatedAtMs = 0L,
            unreadCount = 0,
            lastPreview = snippet,
          )
      }
    }
    return seen.values.toList()
  }

  /**
   * Streams live deltas and presentation/image frames from the persistent Noise /chat/subscribe
   * stream and reconciles with /chat/history seq tracking so text and generated images render
   * cleanly in both main chat and threads.
   */
  suspend fun sendMessageAndCollectReply(
    text: String,
    sessionId: String?,
    baselineSeq: Long,
    onDeltaText: (String) -> Unit,
    onStatusText: (String) -> Unit,
  ): List<ChatMessageItem> {
    connectAndRegister()
    gateway.ensureSubscribed(baselineSeq)

    val nodeId = authRepository.getOrCreateNodeId()
    val tz = TimeZone.getDefault().id.ifBlank { "UTC" }
    val sendStartMs = System.currentTimeMillis()

    val streamPayload =
      buildString {
        append("""{"items":[{"type":"text","text":${q(text)}}],""")
        append(""""node_id":${q(nodeId)},""")
        append(""""capabilities":["chat_cancel","delta_stream","custom_reactions","custom_reactions_facebook_thumbs_up_v1"],""")
        append(""""timezone":${q(tz)}""")
        if (!sessionId.isNullOrBlank()) {
          append(""","session_id":${q(sessionId)},"metadata":{"thread_is_dictation_used":false}""")
        }
        append("}")
      }

    val liveCollected = Collections.synchronizedList(mutableListOf<ChatMessageItem>())
    var gotStreamDone = false
    val streamed = StringBuilder()

    // Collect live Noise WebSocket chat events concurrently with sending /chat/stream so we never miss fast frames
    return coroutineScope {
      val collectorJob =
        launch {
          gateway.chatEvents.collect { ev ->
            val evName = ev.strAny("event", "event_name") ?: ""
            val payload = ev["payload"] as? JsonObject
            val evSid = ev.strAny("session_id") ?: payload?.strAny("session_id")
            val sessionMatches =
              if (sessionId.isNullOrBlank()) {
                evSid.isNullOrBlank() || evSid == "main"
              } else {
                evSid == null || evSid == sessionId
              }
            if (!sessionMatches) return@collect

            val evSeq = ev["seq"]?.jsonPrimitive?.longOrNull ?: 0L
            val evTs = ev["ts_ms"]?.jsonPrimitive?.longOrNull ?: sendStartMs
            if (evSeq > 0L && evSeq <= baselineSeq) return@collect
            if (evSeq == 0L && evTs < sendStartMs - 2_000L) return@collect

            when (evName) {
              "agent.status" -> {
                val actText = payload?.strAny("activity_text", "status_text", "text")
                if (!actText.isNullOrBlank()) {
                  onStatusText(MuseJsonParsers.stripIsolates(actText))
                }
              }
              "delta.text_append" -> {
                val chunk =
                  payload?.get("text")?.jsonPrimitive?.contentOrNull
                    ?: payload?.get("delta")?.jsonPrimitive?.contentOrNull
                    ?: ""
                if (chunk.isNotEmpty()) {
                  streamed.append(chunk)
                  onDeltaText(MuseJsonParsers.stripIsolates(streamed.toString()))
                }
              }
              "delta.presentation", "message.assistant" -> {
                val parsed = MuseJsonParsers.parseSingleChatEvent(ev, fallbackIndex = liveCollected.size)
                if (parsed != null && !parsed.isUser) {
                  liveCollected.add(parsed)
                  if (parsed.text.isNotBlank() && evName == "message.assistant" && streamed.isEmpty()) {
                    onDeltaText(parsed.text)
                  }
                }
                if (evName == "message.assistant") {
                  gotStreamDone = true
                }
              }
              "delta.message_done" -> {
                gotStreamDone = true
              }
            }
          }
        }

      try {
        val sendRes = gateway.callJson("POST", "/chat/stream", streamPayload, timeoutMs = 45_000L)
        val sentMessageId =
          (sendRes as? JsonObject)?.get("message_id")?.jsonPrimitive?.contentOrNull

        // Wait up to 45s for the live stream completion (or exit early once message_done + brief media grace passes)
        withTimeoutOrNull(45_000L) {
          val streamWaitDeadline = System.currentTimeMillis() + 45_000L
          var postDoneDeadline = Long.MAX_VALUE
          while (System.currentTimeMillis() < streamWaitDeadline) {
            if (gotStreamDone) {
              if (postDoneDeadline == Long.MAX_VALUE) {
                postDoneDeadline = System.currentTimeMillis() + 1_200L
              }
              if (System.currentTimeMillis() >= postDoneDeadline) break
            }
            delay(200L)
          }
        }
        collectorJob.cancel()

        // Authoritative poll of /chat/history after `baselineSeq` (catches side-chat replies & persisted widgets/images)
        val deadlineMs = System.currentTimeMillis() + 120_000L
        var seenSeq = baselineSeq
        val collectedReplies = mutableListOf<ChatMessageItem>()
        val seenIds = HashSet<String>()
        var quietDeadline = Long.MAX_VALUE

        while (System.currentTimeMillis() < deadlineMs) {
          val (latestSeq, msgs) = fetchHistory(sessionId = sessionId, limit = 30)
          val newAssistantMsgs =
            msgs.filter { msg ->
              !msg.isUser &&
                msg.seq > seenSeq &&
                (msg.replyToMessageId.isNullOrBlank() || msg.imageUrl != null || msg.quickReplies.isNotEmpty()) &&
                (sentMessageId == null || msg.id != sentMessageId) &&
                seenIds.add(msg.id)
            }
          if (newAssistantMsgs.isNotEmpty()) {
            collectedReplies.addAll(newAssistantMsgs)
            seenSeq = maxOf(seenSeq, latestSeq)
            quietDeadline = System.currentTimeMillis() + 1_200L
          } else if (collectedReplies.isNotEmpty() && System.currentTimeMillis() >= quietDeadline) {
            break
          } else if (gotStreamDone && collectedReplies.isNotEmpty()) {
            break
          } else if (gotStreamDone && liveCollected.isNotEmpty() && System.currentTimeMillis() - sendStartMs > 3_500L) {
            break
          }
          delay(800L)
        }

        // Merge any live Noise WebSocket presentation/image messages not yet present in history
        val existingImgUrls = collectedReplies.mapNotNull { it.imageUrl }.toHashSet()
        synchronized(liveCollected) {
          for (liveMsg in liveCollected) {
            val isDuplicateId = !seenIds.add(liveMsg.id)
            val isDuplicateImg = liveMsg.imageUrl != null && !existingImgUrls.add(liveMsg.imageUrl)
            if (!isDuplicateId && !isDuplicateImg) {
              collectedReplies.add(liveMsg)
            }
          }
        }

        return@coroutineScope collectedReplies
      } catch (e: CancellationException) {
        collectorJob.cancel()
        throw e
      } catch (e: Throwable) {
        collectorJob.cancel()
        throw e
      }
    }
  }

  suspend fun fetchFeed(): List<FeedUnitItem> {
    connectAndRegister()
    val tz = java.net.URLEncoder.encode(TimeZone.getDefault().id.ifBlank { "UTC" }, "UTF-8")
    val res = gateway.callJson("GET", "/api/feed?timezone=$tz")
    return MuseJsonParsers.parseFeed(res)
  }

  suspend fun reactToFeedUnit(unitId: String, reaction: String) {
    connectAndRegister()
    val uid = java.net.URLEncoder.encode(unitId, "UTF-8")
    gateway.callJson(
      "POST",
      "/api/feed/units/$uid/reaction",
      """{"reaction":${q(reaction)}}""",
    )
  }

  suspend fun regenerateFeed() {
    connectAndRegister()
    gateway.callJson("POST", "/api/feed/regenerate", "{}")
  }

  suspend fun fetchIdeas(): List<IdeaCardItem> {
    connectAndRegister()
    val res = gateway.callJson("GET", "/api/idea-cards")
    return MuseJsonParsers.parseIdeas(res)
  }

  suspend fun executeIdea(ideaCardId: String) {
    connectAndRegister()
    val enc = java.net.URLEncoder.encode(ideaCardId, "UTF-8")
    gateway.callJson(
      "POST",
      "/api/idea-cards/$enc/execute",
      """{"ideaCardId":${q(ideaCardId)},"mode":"full"}""",
    )
  }

  suspend fun fetchGoals(): List<GoalItem> {
    connectAndRegister()
    val res = gateway.callJson("GET", "/goals")
    return MuseJsonParsers.parseGoals(res)
  }

  suspend fun deleteGoal(goalId: String) {
    connectAndRegister()
    val enc = java.net.URLEncoder.encode(goalId, "UTF-8")
    gateway.callJson("DELETE", "/goals/$enc")
  }

  suspend fun fetchSpaces(): List<SpaceItem> {
    connectAndRegister()
    val res = gateway.callJson("GET", "/spaces/v2")
    return MuseJsonParsers.parseSpaces(res)
  }

  suspend fun fetchTasksActivityAndApprovals(): Triple<List<ScheduledTaskItem>, List<ActivityEntryItem>, List<ApprovalItem>> =
    coroutineScope {
      connectAndRegister()
      val tasksDef = async { runCatching { MuseJsonParsers.parseTasks(gateway.callJson("GET", "/tasks")) }.getOrDefault(emptyList()) }
      val actDef = async { runCatching { MuseJsonParsers.parseActivities(gateway.callJson("GET", "/activity")) }.getOrDefault(emptyList()) }
      val appDef = async {
        runCatching {
          MuseJsonParsers.parseApprovals(
            gateway.callJson("GET", "/approvals", service = com.example.network.hatch.WireCodec.SERVICE_SENTINEL)
          )
        }.getOrDefault(emptyList())
      }
      Triple(tasksDef.await(), actDef.await(), appDef.await())
    }

  suspend fun toggleTaskEnabled(jobId: String, currentlyEnabled: Boolean) {
    connectAndRegister()
    val enc = URLEncoder.encode(jobId, "UTF-8")
    val action = if (currentlyEnabled) "pause" else "resume"
    try {
      gateway.callJson("POST", "/tasks/$enc/$action", emptyBody = true)
    } catch (e: HatchGatewayException) {
      if (e.status == 404 || e.status == 405) {
        gateway.callJson("POST", "/api/tasks/$enc/$action", emptyBody = true)
      } else {
        throw e
      }
    }
  }

  suspend fun fetchSoulAndMemory(): SoulMemoryOverview = coroutineScope {
    connectAndRegister()
    val soulDef = async {
      readVmTextOrNull("/soul")
        ?: readVmTextOrNull("/api/session/fileserver-read?path=SOUL.md")
        ?: ""
    }
    val memDef = async {
      readVmTextOrNull("/memory")
        ?: readVmTextOrNull("/api/session/fileserver-read?path=MEMORY.md")
        ?: ""
    }
    val rawSoul = soulDef.await()
    val rawMem = memDef.await()
    val entries = MuseJsonParsers.extractMemoryEntries(rawMem)
    val memText = MuseJsonParsers.extractTextPayload(rawMem)
    SoulMemoryOverview(
      soulText = MuseJsonParsers.extractTextPayload(rawSoul),
      memoryText = if (entries.isNotEmpty() && memText.startsWith("{")) "" else memText,
      memoryEntries = entries,
    )
  }

  private suspend fun readVmTextOrNull(path: String): String? =
    runCatching {
      val (_, bytes) = gateway.callBytes("GET", path, timeoutMs = 10_000L)
      bytes.toString(Charsets.UTF_8).takeIf { it.isNotBlank() }
    }.getOrNull()

  suspend fun runTaskNow(jobId: String) {
    connectAndRegister()
    val enc = java.net.URLEncoder.encode(jobId, "UTF-8")
    gateway.callJson("POST", "/tasks/$enc/run", """{"job_id":${q(jobId)}}""", timeoutMs = 60_000L)
  }

  suspend fun fetchAccountOverview(): MuseAccountOverview =
    coroutineScope {
      val vmId = connectAndRegister()
      val identityDef = async { runCatching { gateway.callJson("GET", "/identity") }.getOrNull() }
      val modelDef = async { runCatching { gateway.callJson("GET", "/model") }.getOrNull() }
      val walletDef = async { runCatching { gateway.callJson("GET", "/wallet") }.getOrNull() }
      val healthDef = async { runCatching { gateway.callJson("GET", "/healthz") }.getOrNull() }
      val channelsDef = async { runCatching { gateway.callJson("GET", "/channels/status") }.getOrNull() }
      val connectorsDef = async { runCatching { gateway.callJson("GET", "/connectors") }.getOrNull() }
      val inviteDef = async { runCatching { fetchInviteInfo() }.getOrNull() }
      val usageDef = async { runCatching { fetchTokenUsage() }.getOrNull() }

      val idObj = identityDef.await() as? JsonObject
      val modelObj = modelDef.await() as? JsonObject
      val walletObj = walletDef.await() as? JsonObject
      val healthObj = healthDef.await() as? JsonObject
      val inviteObj = inviteDef.await()
      val usageObj = usageDef.await()

      val agentName =
        idObj?.strAny("agent_name", "muse_name", "assistant_name", "display_name")
          ?: "Muse"
      val userDisplayName =
        idObj?.strAny("user_name", "full_name", "name") ?: ""
      val userHandle =
        idObj?.strAny("muse_id", "handle", "email") ?: ""

      val modelName =
        modelObj?.strAny("model", "active_model", "name", "display_name") ?: ""
      val healthStatus =
        healthObj?.strAny("all_healthy", "status") ?: "CONNECTED"
      val planName =
        walletObj?.strAny("plan_name", "tier", "plan") ?: (usageObj?.subscriptionType ?: "")
      val credits =
        usageObj?.topupRowValueLabel?.takeIf { it.isNotBlank() }
          ?: walletObj?.strAny("balance_display", "credits", "remaining_credits", "weekly_usage")
          ?: ""

      val avatarUrl =
        idObj?.strAny("avatar_url", "image_url", "profile_picture_url", "icon_url") ?: ""

      MuseAccountOverview(
        agentName = MuseJsonParsers.stripIsolates(agentName),
        userDisplayName = MuseJsonParsers.stripIsolates(userDisplayName),
        userHandle = userHandle,
        activeModel = modelName,
        vmId = vmId,
        vmHealth = healthStatus,
        planName = planName,
        creditsDisplay = credits,
        avatarUrl = avatarUrl,
        channels = channelsDef.await()?.let(MuseJsonParsers::parseChannels).orEmpty(),
        connectors = connectorsDef.await()?.let(MuseJsonParsers::parseConnectors).orEmpty(),
        inviteInfo = inviteObj,
        tokenUsage = usageObj,
        rawIdentityJson = idObj?.toString().orEmpty(),
        rawWalletJson = walletObj?.toString().orEmpty(),
        rawHealthJson = healthObj?.toString().orEmpty(),
      )
    }

  suspend fun fetchInviteInfo(): InviteInfo = withContext(Dispatchers.IO) {
    val req =
      Request.Builder()
        .url("https://muse.ai/api/hatch/invite")
        .get()
        .header("Accept", "application/json")
        .header("Referer", "https://muse.ai/settings")
        .build()
    try {
      val baseInfo =
        authRepository.httpClient.newCall(req).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (!resp.isSuccessful || raw.isBlank()) return@use InviteInfo()
          val obj = json.parseToJsonElement(raw).jsonObject
          MuseJsonParsers.parseInviteInfo(obj)
        }
      val (viewerId, sessionBindingId) = ensureIdentityIds()
      val revealed =
        if (!viewerId.isNullOrBlank() && !sessionBindingId.isNullOrBlank()) {
          checkInviteRevealStatus(viewerId, sessionBindingId) ?: baseInfo.isRevealed
        } else {
          baseInfo.isRevealed
        }
      baseInfo.copy(isRevealed = revealed)
    } catch (_: Throwable) {
      InviteInfo()
    }
  }

  suspend fun revealInviteCode(): InviteInfo = withContext(Dispatchers.IO) {
    val (viewerId, sessionBindingId) = ensureIdentityIds()
    if (!viewerId.isNullOrBlank() && !sessionBindingId.isNullOrBlank()) {
      val req =
        Request.Builder()
          .url("https://muse.ai")
          .post("""[{"viewerId":${q(viewerId)},"sessionBindingId":${q(sessionBindingId)}}]""".toRequestBody("text/plain;charset=UTF-8".toMediaType()))
          .header("Content-Type", "text/plain;charset=UTF-8")
          .header("next-action", "40122a5a7ff465a059e1c629897b7f9e398bbc8ebf")
          .header("Origin", "https://muse.ai")
          .header("Referer", "https://muse.ai/settings")
          .build()
      runCatching {
        authRepository.httpClient.newCall(req).execute().use { resp ->
          resp.body?.string().orEmpty()
        }
      }
    }
    fetchInviteInfo()
  }

  private suspend fun checkInviteRevealStatus(viewerId: String, sessionBindingId: String): Boolean? =
    withContext(Dispatchers.IO) {
      val req =
        Request.Builder()
          .url("https://muse.ai")
          .post("""[{"viewerId":${q(viewerId)},"sessionBindingId":${q(sessionBindingId)}}]""".toRequestBody("text/plain;charset=UTF-8".toMediaType()))
          .header("Content-Type", "text/plain;charset=UTF-8")
          .header("next-action", "409fde3f0a348abae089b7c5d6b5393d7eed20f359")
          .header("Origin", "https://muse.ai")
          .header("Referer", "https://muse.ai/settings")
          .build()
      try {
        authRepository.httpClient.newCall(req).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (!resp.isSuccessful || raw.isBlank()) return@use null
          Regex(""""isRevealed"\s*:\s*(true|false)""").find(raw)?.groupValues?.get(1)?.toBooleanStrictOrNull()
        }
      } catch (_: Throwable) {
        null
      }
    }

  private suspend fun ensureIdentityIds(): Pair<String?, String?> {
    var vId = authRepository.getViewerId()
    var sbId = authRepository.getSessionBindingId()
    if (vId.isNullOrBlank() || sbId.isNullOrBlank()) {
      runCatching { authRepository.checkAuthAdmission() }
      vId = authRepository.getViewerId()
      sbId = authRepository.getSessionBindingId()
    }
    return vId to sbId
  }

  suspend fun fetchStripePublishableKey(): String? = withContext(Dispatchers.IO) {
    val req =
      Request.Builder()
        .url("https://muse.ai/api/checkout/stripe/publishable-key")
        .get()
        .header("Accept", "application/json")
        .header("Referer", "https://muse.ai/settings")
        .build()
    try {
      authRepository.httpClient.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful || raw.isBlank()) return@use null
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
        obj?.strAny("publishableKey", "publishable_key", "key")
      }
    } catch (_: Throwable) {
      null
    }
  }

  suspend fun redeemInviteCode(code: String): RedeemCodeResult = withContext(Dispatchers.IO) {
    val clean = code.trim().uppercase()
    val payload = """{"code":${q(clean)},"supportsRedemptionStatus":true}"""
    val req =
      Request.Builder()
        .url("https://muse.ai/api/hatch/invite-code/redeem")
        .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
        .header("Content-Type", "application/json")
        .header("Origin", "https://muse.ai")
        .header("Referer", "https://muse.ai/settings")
        .build()
    try {
      authRepository.httpClient.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
        val success = resp.isSuccessful && (obj?.bool("success") != false)
        val redStatus = obj?.strAny("redemptionStatus", "status")
        val waitStatus = obj?.strAny("waitlistStatus")
        val err = if (!success) (obj?.strAny("error", "message") ?: "HTTP ${resp.code}: $raw") else null
        RedeemCodeResult(
          success = success,
          redemptionStatus = redStatus,
          waitlistStatus = waitStatus,
          errorMessage = err,
        )
      }
    } catch (e: Throwable) {
      RedeemCodeResult(success = false, errorMessage = e.message ?: e.toString())
    }
  }

  suspend fun fetchTokenUsage(): TokenUsageInfo? = withContext(Dispatchers.IO) {
    val req =
      Request.Builder()
        .url("https://muse.ai")
        .post("""[{"includeAgreement":true}]""".toRequestBody("text/plain;charset=UTF-8".toMediaType()))
        .header("Content-Type", "text/plain;charset=UTF-8")
        .header("next-action", "406cd44441421b58cea8309747129141947de9f499")
        .header("Origin", "https://muse.ai")
        .header("Referer", "https://muse.ai/settings")
        .build()
    try {
      authRepository.httpClient.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful || raw.isBlank()) return@use null

        val subType = Regex(""""subscriptionType"\s*:\s*"([^"]+)"""").find(raw)?.groupValues?.get(1) ?: ""
        val tier = Regex(""""tierId"\s*:\s*"([^"]+)"""").find(raw)?.groupValues?.get(1) ?: ""
        val pct = Regex(""""percentUsed"\s*:\s*([0-9]+)""").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val subTitle = Regex(""""statusSubtitle"\s*:\s*"([^"]+)"""").find(raw)?.groupValues?.get(1) ?: ""
        val topBalance = Regex(""""topupBalance"\s*:\s*([0-9]+)""").find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val topTotal = Regex(""""topupTotal"\s*:\s*([0-9]+)""").find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val topRowLabel = Regex(""""topupRowLabel"\s*:\s*"([^"]+)"""").find(raw)?.groupValues?.get(1) ?: ""
        val topRowValue = Regex(""""topupRowValueLabel"\s*:\s*"([^"]+)"""").find(raw)?.groupValues?.get(1) ?: ""

        TokenUsageInfo(
          subscriptionType = subType,
          tierId = tier,
          percentUsed = pct,
          statusSubtitle = subTitle,
          topupBalance = topBalance,
          topupTotal = topTotal,
          topupRowLabel = topRowLabel,
          topupRowValueLabel = topRowValue,
        )
      }
    } catch (_: Throwable) {
      null
    }
  }

  suspend fun fetchSettingsMeta(): String? = withContext(Dispatchers.IO) {
    val req =
      Request.Builder()
        .url("https://muse.ai")
        .post("""["settings"]""".toRequestBody("text/plain;charset=UTF-8".toMediaType()))
        .header("Content-Type", "text/plain;charset=UTF-8")
        .header("next-action", "40402f14adc13b21a3ba939cfa3ca3cbaa55192980")
        .header("Origin", "https://muse.ai")
        .header("Referer", "https://muse.ai/settings")
        .build()
    runCatching {
      authRepository.httpClient.newCall(req).execute().use { resp ->
        resp.body?.string()?.takeIf { resp.isSuccessful && it.isNotBlank() }
      }
    }.getOrNull()
  }

  suspend fun loadThreadRsc(threadId: String): String? = withContext(Dispatchers.IO) {
    val req =
      Request.Builder()
        .url("https://muse.ai/thread/${URLEncoder.encode(threadId, "UTF-8")}")
        .get()
        .header("rsc", "1")
        .header("Accept", "text/x-component")
        .header("Referer", "https://muse.ai/")
        .build()
    try {
      authRepository.httpClient.newCall(req).execute().use { resp ->
        resp.body?.string()
      }
    } catch (_: Throwable) {
      null
    }
  }

  /**
   * Builds a Coil ImageLoader backed by the live authenticated OkHttpClient AND a custom fetcher
   * supporting inline data:image base64 URIs, noise-vm:// fileserver paths over the encrypted
   * Noise XX tunnel, and /api/session/fileserver-read fallback.
   */
  fun createAuthenticatedImageLoader(context: Context): ImageLoader =
    ImageLoader.Builder(context.applicationContext)
      .okHttpClient { authRepository.httpClient }
      .components {
        add(MuseMediaFetcherFactory())
      }
      .crossfade(true)
      .build()

  private inner class MuseMediaFetcherFactory : Fetcher.Factory<Uri> {
    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
      val scheme = data.scheme.orEmpty()
      val host = data.host.orEmpty()
      val path = data.encodedPath.orEmpty()
      return when {
        scheme.equals("data", ignoreCase = true) -> DataUriFetcher(data.toString(), options)
        scheme.equals("noise-vm", ignoreCase = true) -> NoiseVmMediaFetcher(data, options)
        host.equals("muse.ai", ignoreCase = true) &&
          (path.contains("/api/session/fileserver-read") || path.contains("/api/image-proxy")) ->
          MuseHttpOrNoiseFetcher(data, options)
        else -> null
      }
    }
  }

  private inner class DataUriFetcher(
    private val dataUri: String,
    private val options: Options,
  ) : Fetcher {
    override suspend fun fetch(): FetchResult {
      val commaIdx = dataUri.indexOf(',')
      if (commaIdx <= 0) throw IOException("Malformed data URI")
      val meta = dataUri.substring(5, commaIdx)
      val mimeType = meta.substringBefore(';').ifBlank { "image/png" }
      val payload = dataUri.substring(commaIdx + 1)
      val bytes =
        if (meta.contains(";base64", ignoreCase = true)) {
          Base64.decode(payload, Base64.DEFAULT)
        } else {
          payload.toByteArray(Charsets.UTF_8)
        }
      val buffer = Buffer().write(bytes)
      return SourceResult(
        source = ImageSource(source = buffer, context = options.context),
        mimeType = mimeType,
        dataSource = DataSource.MEMORY,
      )
    }
  }

  private inner class NoiseVmMediaFetcher(
    private val uri: Uri,
    private val options: Options,
  ) : Fetcher {
    override suspend fun fetch(): FetchResult {
      val vmPath = uri.getQueryParameter("path") ?: uri.path.orEmpty()
      val encPath = URLEncoder.encode(vmPath, "UTF-8")
      val rpcPath = "/api/session/fileserver-read?path=$encPath"

      val rpcResult =
        runCatching { gateway.callBytes("GET", rpcPath, timeoutMs = 25_000L) }
          .recoverCatching {
            gateway.callBytes("POST", "/api/session/fileserver-read", """{"path":${q(vmPath)}}""", timeoutMs = 25_000L)
          }

      val (headers, bytes) =
        rpcResult.getOrElse {
          fetchBytesViaHttp("https://muse.ai$rpcPath")
        }

      val ct =
        headers.firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value
          ?: guessMimeFromPath(vmPath)
      val buffer = Buffer().write(bytes)
      return SourceResult(
        source = ImageSource(source = buffer, context = options.context),
        mimeType = ct,
        dataSource = DataSource.NETWORK,
      )
    }
  }

  private inner class MuseHttpOrNoiseFetcher(
    private val uri: Uri,
    private val options: Options,
  ) : Fetcher {
    override suspend fun fetch(): FetchResult {
      val urlStr = uri.toString()
      val httpTry = runCatching { fetchBytesViaHttp(urlStr) }
      val (headers, bytes) =
        httpTry.getOrElse {
          val pathWithQuery =
            buildString {
              append(uri.encodedPath ?: "/")
              if (!uri.encodedQuery.isNullOrBlank()) {
                append('?').append(uri.encodedQuery)
              }
            }
          gateway.callBytes("GET", pathWithQuery, timeoutMs = 25_000L)
        }
      val ct =
        headers.firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value
          ?: guessMimeFromPath(uri.toString())
      val buffer = Buffer().write(bytes)
      return SourceResult(
        source = ImageSource(source = buffer, context = options.context),
        mimeType = ct,
        dataSource = DataSource.NETWORK,
      )
    }
  }

  private suspend fun fetchBytesViaHttp(url: String): Pair<List<com.example.network.hatch.WireCodec.WireHeader>, ByteArray> =
    withContext(Dispatchers.IO) {
      val req =
        Request.Builder()
          .url(url)
          .get()
          .header("Referer", "https://muse.ai/")
          .build()
      authRepository.httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
        val bytes = resp.body?.bytes() ?: throw IOException("Empty image body")
        val ct = resp.header("content-type").orEmpty()
        if (ct.contains("text/html", ignoreCase = true) || bytes.isEmpty()) {
          throw IOException("Unexpected non-image response")
        }
        val headers =
          listOfNotNull(
            ct.takeIf { it.isNotBlank() }?.let { com.example.network.hatch.WireCodec.WireHeader("content-type", it) }
          )
        headers to bytes
      }
    }

  private fun guessMimeFromPath(path: String): String =
    when {
      path.endsWith(".jpg", ignoreCase = true) || path.endsWith(".jpeg", ignoreCase = true) -> "image/jpeg"
      path.endsWith(".webp", ignoreCase = true) -> "image/webp"
      path.endsWith(".gif", ignoreCase = true) -> "image/gif"
      else -> "image/png"
    }

  private fun JsonObject.bool(vararg keys: String): Boolean? {
    for (k in keys) {
      val v = this[k]?.let { runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull() }
      if (v != null) return v
    }
    return null
  }

  private fun JsonObject.strAny(vararg keys: String): String? {
    for (k in keys) {
      val v = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
      if (!v.isNullOrBlank()) return v
    }
    return null
  }

  private fun q(value: String): String =
    buildString {
      append('"')
      for (c in value) {
        when (c) {
          '"' -> append("\\\"")
          '\\' -> append("\\\\")
          '\n' -> append("\\n")
          '\r' -> append("\\r")
          '\t' -> append("\\t")
          else -> append(c)
        }
      }
      append('"')
    }
}
