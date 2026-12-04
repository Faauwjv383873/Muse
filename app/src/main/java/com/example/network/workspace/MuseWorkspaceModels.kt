package com.example.network.workspace

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

enum class MuseNavTab {
  CHAT,
  FEED,
  IDEAS,
  GOALS,
  SPACES,
  TASKS,
  SETTINGS,
  SESSION_INSPECTOR,
}

enum class VmConnectionPhase {
  DISCONNECTED,
  CONNECTING,
  WAKING,
  CONNECTED,
  GEO_GATED,
  ERROR,
}

data class ChatSessionSummary(
  val sessionId: String,
  val title: String,
  val isThread: Boolean,
  val pinned: Boolean,
  val archived: Boolean,
  val updatedAtMs: Long,
  val unreadCount: Int,
  val lastPreview: String?,
)

data class ChatWidgetOption(
  val text: String,
  val buttonStyle: String = "dotted_lines",
)

data class ChatMessageItem(
  val id: String,
  val seq: Long,
  val isUser: Boolean,
  val text: String,
  val timestampMs: Long,
  val isStreaming: Boolean = false,
  val presentationKind: String? = null,
  val imageUrl: String? = null,
  val quickReplies: List<ChatWidgetOption> = emptyList(),
  val replyToMessageId: String? = null,
)

data class FeedUnitItem(
  val unitId: String,
  val title: String,
  val summary: String,
  val sourceLabel: String,
  val localDate: String,
  val editionKind: String,
  val userReaction: String? = null,
)

data class IdeaCardItem(
  val ideaId: String,
  val title: String,
  val description: String,
  val category: String,
  val kind: String,
)

data class GoalItem(
  val goalId: String,
  val title: String,
  val subtitle: String,
  val status: String,
  val source: String,
)

data class SpaceItem(
  val spaceId: String,
  val slug: String,
  val name: String,
  val runtime: String,
  val constructionStatus: String,
  val isShared: Boolean,
)

data class ScheduledTaskItem(
  val jobId: String,
  val title: String,
  val cadence: String,
  val mode: String,
  val enabled: Boolean,
  val pausable: Boolean,
  val nextRunAtSec: Long?,
)

data class ActivityEntryItem(
  val id: String,
  val title: String,
  val date: String,
  val status: String,
)

data class ApprovalItem(
  val approvalId: String,
  val title: String,
  val summary: String,
  val connector: String?,
)

data class ConnectorItem(
  val id: String,
  val name: String,
  val description: String,
  val state: String,
  val needsReauth: Boolean,
)

data class ChannelStatusItem(
  val id: String,
  val name: String,
  val connected: Boolean,
  val detail: String,
)

data class InviteInfo(
  val inviteState: String = "ELIGIBLE",
  val showGift: Boolean = true,
  val title: String = "Invite friends and get additional usage",
  val subtitle: String = "Invite a friend and you'll both get 1 billion Muse tokens when they redeem your code in Settings within 48 hours of joining.",
  val hasRedeemedInviteCode: Boolean = false,
)

data class RedeemCodeResult(
  val success: Boolean,
  val redemptionStatus: String? = null,
  val waitlistStatus: String? = null,
  val errorMessage: String? = null,
)

data class TokenUsageInfo(
  val subscriptionType: String = "FREE",
  val tierId: String = "hatch_free",
  val percentUsed: Int = 0,
  val statusSubtitle: String = "",
  val topupBalance: Long = 0L,
  val topupTotal: Long = 0L,
  val topupRowLabel: String = "",
  val topupRowValueLabel: String = "",
)

data class MuseAccountOverview(
  val agentName: String = "Muse",
  val userDisplayName: String = "",
  val userHandle: String = "",
  val activeModel: String = "",
  val vmId: String = "",
  val vmHealth: String = "",
  val planName: String = "",
  val creditsDisplay: String = "",
  val avatarUrl: String = "",
  val channels: List<ChannelStatusItem> = emptyList(),
  val connectors: List<ConnectorItem> = emptyList(),
  val inviteInfo: InviteInfo? = null,
  val tokenUsage: TokenUsageInfo? = null,
  val rawIdentityJson: String = "",
  val rawWalletJson: String = "",
  val rawHealthJson: String = "",
)

/**
 * Tolerant JSON parsing helpers for Hatch VM payloads across client/server revisions.
 */
object MuseJsonParsers {

  fun stripIsolates(raw: String): String =
    raw
      .replace("\u2068", "")
      .replace("\u2069", "")
      .trim()

  private fun JsonObject.str(vararg keys: String): String? {
    for (k in keys) {
      val v = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
      if (!v.isNullOrBlank()) return v
    }
    return null
  }

  private fun JsonObject.bool(vararg keys: String): Boolean? {
    for (k in keys) {
      val v = this[k]?.let { runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull() }
      if (v != null) return v
    }
    return null
  }

  private fun JsonObject.longVal(vararg keys: String): Long? {
    for (k in keys) {
      val v = this[k]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }
      if (v != null) return v
    }
    return null
  }

  private fun JsonObject.intVal(vararg keys: String): Int? {
    for (k in keys) {
      val v = this[k]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
      if (v != null) return v
    }
    return null
  }

  private fun JsonObject.obj(key: String): JsonObject? =
    this[key]?.let { runCatching { it.jsonObject }.getOrNull() }

  private fun JsonObject.arr(key: String): JsonArray? =
    this[key]?.let { runCatching { it.jsonArray }.getOrNull() }

  fun parseSessions(root: JsonElement): List<ChatSessionSummary> {
    val obj = root as? JsonObject ?: return emptyList()
    val list = obj.arr("sessions") ?: obj.arr("items") ?: return emptyList()
    return list.mapNotNull { el ->
      val item = el as? JsonObject ?: return@mapNotNull null
      val sid = item.str("session_id", "id") ?: return@mapNotNull null
      val archived = item.bool("archived") == true
      if (archived) return@mapNotNull null
      ChatSessionSummary(
        sessionId = sid,
        title = stripIsolates(item.str("title", "name") ?: "Untitled chat"),
        isThread = item.bool("is_thread") ?: true,
        pinned = item.bool("pinned") == true,
        archived = false,
        updatedAtMs = item.longVal("updated_at_ms", "created_at_ms") ?: 0L,
        unreadCount = item.intVal("unread_count") ?: 0,
        lastPreview = item.str("last_message_preview", "snippet")?.let(::stripIsolates),
      )
    }.sortedWith(
      compareByDescending<ChatSessionSummary> { it.pinned }
        .thenByDescending { it.updatedAtMs }
    )
  }

  fun parseHistoryEvents(root: JsonElement): Pair<Long, List<ChatMessageItem>> {
    val obj = root as? JsonObject ?: return 0L to emptyList()
    val events = obj.arr("chat_events") ?: obj.arr("events") ?: return 0L to emptyList()
    var maxSeq = 0L
    val messages = mutableListOf<ChatMessageItem>()

    for (el in events) {
      val ev = el as? JsonObject ?: continue
      val seq = ev.longVal("seq") ?: 0L
      if (seq > maxSeq) maxSeq = seq

      val eventName = ev.str("event_name", "event") ?: ""
      val payload = ev.obj("payload")
      val role = payload?.str("role") ?: ""
      val isUser = eventName == "message.user" || role == "user"
      val isAssistant =
        eventName == "message.assistant" ||
          eventName == "delta.presentation" ||
          role == "assistant"

      if (!isUser && !isAssistant) continue

      val replyTo = ev.str("reply_to_message_id") ?: payload?.str("reply_to_message_id")
      val rawText =
        payload?.str("display_text", "fallback_text", "content", "text")
          ?: ev.str("display_text", "content", "text")
          ?: extractContentArrayText(payload?.arr("content"))
          ?: ""

      val quickReplies = extractWidgetOptions(payload)
      val imageUrl = extractImageUrl(ev, payload, rawText)
      val cleanedText = cleanWidgetTokens(stripIsolates(rawText))
      val presentationKind =
        if (eventName == "delta.presentation") {
          payload?.str("kind") ?: if (imageUrl != null) "image" else "card"
        } else if (imageUrl != null) {
          "image"
        } else {
          null
        }

      if (cleanedText.isBlank() && quickReplies.isEmpty() && imageUrl == null) continue

      val msgId =
        payload?.str("message_id")
          ?: ev.str("message_id")
          ?: "seq_${seq}_${messages.size}"
      val tsMs = ev.longVal("ts_ms", "created_at_ms") ?: payload?.longVal("ts_ms") ?: 0L

      messages.add(
        ChatMessageItem(
          id = msgId,
          seq = seq,
          isUser = isUser,
          text = cleanedText,
          timestampMs = tsMs,
          presentationKind = presentationKind,
          imageUrl = imageUrl,
          quickReplies = quickReplies,
          replyToMessageId = replyTo,
        )
      )
    }

    return maxSeq to messages.sortedBy { it.seq }
  }

  fun extractImageUrl(ev: JsonObject, payload: JsonObject?, rawText: String): String? {
    // 1. Direct presentation or data fields
    val presData = payload?.obj("data") ?: payload?.obj("presentation")?.obj("data") ?: payload?.obj("presentation")
    val directUrl =
      presData?.str("url", "image_url", "image", "uri", "src", "download_url", "media_url", "original_url", "thumbnail_url")
        ?: payload?.str("url", "image_url", "image", "uri", "src", "media_url")
        ?: ev.str("url", "image_url", "uri")
    if (!directUrl.isNullOrBlank()) {
      return normalizeUrl(directUrl)
    }

    // 2. Nested image/media object
    val nestedImg = presData?.obj("image") ?: payload?.obj("image") ?: presData?.obj("media")
    val nestedUrl = nestedImg?.str("url", "image_url", "uri", "src")
    if (!nestedUrl.isNullOrBlank()) {
      return normalizeUrl(nestedUrl)
    }

    // 3. Resources or attachments array
    val resources =
      payload?.arr("resources")
        ?: ev.arr("resources")
        ?: payload?.arr("attachments")
        ?: ev.arr("attachments")
    if (resources != null) {
      for (rEl in resources) {
        val r = rEl as? JsonObject ?: continue
        val u = r.str("url", "uri", "download_url", "image_url", "src") ?: continue
        val mime = r.str("mime_type", "type") ?: ""
        val isImg = mime.startsWith("image/") ||
          u.contains(".png", ignoreCase = true) ||
          u.contains(".jpg", ignoreCase = true) ||
          u.contains(".jpeg", ignoreCase = true) ||
          u.contains(".webp", ignoreCase = true) ||
          u.contains("fbcdn.net", ignoreCase = true) ||
          u.contains("metaaiusercontent.com", ignoreCase = true)
        if (isImg) {
          return normalizeUrl(u)
        }
      }
      if (payload?.str("kind") == "image" || ev.str("event_name") == "delta.presentation") {
        for (rEl in resources) {
          val r = rEl as? JsonObject ?: continue
          val u = r.str("url", "uri", "download_url")
          if (!u.isNullOrBlank()) return normalizeUrl(u)
        }
      }
    }

    // 4. Markdown image syntax in text: ![alt](url)
    val mdMatch = Regex("""!\[.*?\]\((https?://[^\s\)]+)\)""").find(rawText)
    if (mdMatch != null) {
      return mdMatch.groupValues[1]
    }

    // 5. Raw URL matching known image hosts or extensions
    val urlMatch = Regex("""(https?://[^\s"'<>]+\.(?:png|jpg|jpeg|webp|gif)(?:\?[^\s"'<>]*)?)""", RegexOption.IGNORE_CASE).find(rawText)
    if (urlMatch != null) {
      return urlMatch.groupValues[1]
    }
    val metaAiCdnMatch = Regex("""(https?://[^\s"'<>]*(?:fbcdn\.net|metaaiusercontent\.com)[^\s"'<>]*)""", RegexOption.IGNORE_CASE).find(rawText)
    if (metaAiCdnMatch != null) {
      return metaAiCdnMatch.groupValues[1]
    }

    // 6. Deep search inside payload for any URL if kind is image
    if (payload != null && (payload.str("kind") == "image" || ev.str("event_name") == "delta.presentation")) {
      val found = findImageUrlRecursively(payload)
      if (found != null) return normalizeUrl(found)
    }

    return null
  }

  private fun findImageUrlRecursively(obj: JsonObject): String? {
    for ((key, value) in obj.entries) {
      when (value) {
        is JsonObject -> {
          val sub = findImageUrlRecursively(value)
          if (sub != null) return sub
        }
        is JsonArray -> {
          for (el in value) {
            if (el is JsonObject) {
              val sub = findImageUrlRecursively(el)
              if (sub != null) return sub
            }
          }
        }
        else -> {
          val s = runCatching { value.jsonPrimitive.contentOrNull }.getOrNull()
          if (!s.isNullOrBlank() && (
              key.contains("url", ignoreCase = true) ||
              key.contains("image", ignoreCase = true) ||
              key.contains("src", ignoreCase = true) ||
              key.contains("uri", ignoreCase = true)
            )) {
            if (s.startsWith("http://") || s.startsWith("https://") || s.startsWith("/api/") || s.startsWith("/media/")) {
              return s
            }
          }
        }
      }
    }
    return null
  }

  private fun normalizeUrl(url: String): String {
    val trimmed = stripIsolates(url)
    return when {
      trimmed.startsWith("//") -> "https:$trimmed"
      trimmed.startsWith("/") -> "https://muse.ai$trimmed"
      else -> trimmed
    }
  }

  private fun extractContentArrayText(arr: JsonArray?): String? {
    if (arr == null) return null
    val parts =
      arr.mapNotNull { el ->
        (el as? JsonObject)?.str("text", "display_text")
      }
    return parts.joinToString("\n").takeIf { it.isNotBlank() }
  }

  private fun extractWidgetOptions(payload: JsonObject?): List<ChatWidgetOption> {
    val widgets = payload?.arr("widgets") ?: return emptyList()
    val out = mutableListOf<ChatWidgetOption>()
    for (wEl in widgets) {
      val w = wEl as? JsonObject ?: continue
      val wData = w.obj("data") ?: continue
      val buttonStyle = wData.str("button_style") ?: "dotted_lines"
      val opts = wData.arr("options") ?: continue
      for (optEl in opts) {
        val label =
          when (optEl) {
            is JsonObject -> optEl.str("label", "text", "title", "value")
            else -> runCatching { optEl.jsonPrimitive.contentOrNull }.getOrNull()
          }
        if (!label.isNullOrBlank()) {
          out.add(ChatWidgetOption(text = stripIsolates(label), buttonStyle = buttonStyle))
        }
      }
    }
    return out
  }

  private fun cleanWidgetTokens(text: String): String =
    text
      .replace(Regex("""\[\[?hatch_widget:[^\]]+\]?\]"""), "")
      .replace(Regex("""!\[.*?\]\((https?://[^\s\)]+)\)"""), "")
      .trim()

  fun parseFeed(root: JsonElement): List<FeedUnitItem> {
    val obj = root as? JsonObject ?: return emptyList()
    val out = mutableListOf<FeedUnitItem>()
    val days = obj.arr("days") ?: obj.arr("feed")
    if (days != null) {
      for (dayEl in days) {
        val day = dayEl as? JsonObject ?: continue
        val date = day.str("local_date", "date") ?: ""
        val editions = day.arr("editions") ?: continue
        for (edEl in editions) {
          val ed = edEl as? JsonObject ?: continue
          val edKind = ed.str("kind", "title") ?: "daily"
          val units = ed.arr("units") ?: continue
          for (uEl in units) {
            val u = uEl as? JsonObject ?: continue
            val uid = u.str("unit_id", "id") ?: continue
            out.add(
              FeedUnitItem(
                unitId = uid,
                title = stripIsolates(u.str("title", "headline") ?: "Feed update"),
                summary = stripIsolates(u.str("summary", "subtitle", "body", "snippet") ?: ""),
                sourceLabel = stripIsolates(u.str("source_name", "source", "category") ?: edKind),
                localDate = date,
                editionKind = edKind,
                userReaction = u.str("user_reaction", "reaction"),
              )
            )
          }
        }
      }
    } else {
      val units = obj.arr("units") ?: obj.arr("items") ?: return emptyList()
      for (uEl in units) {
        val u = uEl as? JsonObject ?: continue
        val uid = u.str("unit_id", "id") ?: continue
        out.add(
          FeedUnitItem(
            unitId = uid,
            title = stripIsolates(u.str("title", "headline") ?: "Feed update"),
            summary = stripIsolates(u.str("summary", "subtitle", "body") ?: ""),
            sourceLabel = stripIsolates(u.str("source", "category") ?: "Feed"),
            localDate = u.str("local_date", "date") ?: "",
            editionKind = u.str("kind") ?: "",
            userReaction = u.str("user_reaction", "reaction"),
          )
        )
      }
    }
    return out
  }

  fun parseIdeas(root: JsonElement): List<IdeaCardItem> {
    val obj = root as? JsonObject ?: return emptyList()
    val out = mutableListOf<IdeaCardItem>()
    val sections = obj.arr("sections")
    if (sections != null) {
      for (secEl in sections) {
        val sec = secEl as? JsonObject ?: continue
        val secTitle = sec.str("title", "category") ?: "Ideas"
        val cards = sec.arr("cards") ?: sec.arr("ideas") ?: continue
        for (cEl in cards) {
          val c = cEl as? JsonObject ?: continue
          val id = c.str("idea_id", "ideaCardId", "id") ?: continue
          out.add(
            IdeaCardItem(
              ideaId = id,
              title = stripIsolates(c.str("title", "name") ?: "Idea"),
              description = stripIsolates(c.str("subtitle", "description", "prompt") ?: ""),
              category = stripIsolates(secTitle),
              kind = c.str("kind") ?: "",
            )
          )
        }
      }
    }
    val flat = obj.arr("ideas") ?: obj.arr("cards")
    if (flat != null && out.isEmpty()) {
      for (cEl in flat) {
        val c = cEl as? JsonObject ?: continue
        val id = c.str("idea_id", "ideaCardId", "id") ?: continue
        out.add(
          IdeaCardItem(
            ideaId = id,
            title = stripIsolates(c.str("title", "name") ?: "Idea"),
            description = stripIsolates(c.str("subtitle", "description", "prompt") ?: ""),
            category = stripIsolates(c.str("category", "kind") ?: "Suggested"),
            kind = c.str("kind") ?: "",
          )
        )
      }
    }
    return out
  }

  fun parseGoals(root: JsonElement): List<GoalItem> {
    val obj = root as? JsonObject ?: return emptyList()
    val arr = obj.arr("goals") ?: obj.arr("items") ?: return emptyList()
    return arr.mapNotNull { el ->
      val g = el as? JsonObject ?: return@mapNotNull null
      val id = g.str("id", "goal_id") ?: return@mapNotNull null
      GoalItem(
        goalId = id,
        title = stripIsolates(g.str("title", "name") ?: "Goal"),
        subtitle = stripIsolates(g.str("subtitle", "summary", "description") ?: ""),
        status = g.str("status") ?: "active",
        source = g.str("source") ?: "",
      )
    }
  }

  fun parseSpaces(root: JsonElement): List<SpaceItem> {
    val obj = root as? JsonObject ?: return emptyList()
    val arr = obj.arr("spaces") ?: obj.arr("items") ?: return emptyList()
    return arr.mapNotNull { el ->
      val s = el as? JsonObject ?: return@mapNotNull null
      val slug = s.str("slug", "space_id", "id") ?: return@mapNotNull null
      SpaceItem(
        spaceId = s.str("space_id", "id") ?: slug,
        slug = slug,
        name = stripIsolates(s.str("name", "title") ?: slug),
        runtime = s.str("runtime") ?: "",
        constructionStatus = s.str("construction_status") ?: "ready",
        isShared = s.bool("is_shared") == true,
      )
    }
  }

  fun parseTasks(root: JsonElement): List<ScheduledTaskItem> {
    val obj = root as? JsonObject ?: return emptyList()
    val arr = obj.arr("schedules") ?: obj.arr("tasks") ?: return emptyList()
    return arr.mapNotNull { el ->
      val t = el as? JsonObject ?: return@mapNotNull null
      val id = t.str("id", "job_id") ?: return@mapNotNull null
      ScheduledTaskItem(
        jobId = id,
        title = stripIsolates(t.str("title", "name", "schedule_key") ?: id),
        cadence = t.str("cadence", "cron") ?: t.str("mode") ?: "scheduled",
        mode = t.str("mode") ?: "",
        enabled = t.bool("enabled") ?: true,
        pausable = t.bool("pausable") ?: true,
        nextRunAtSec = t.longVal("next_run_at_utc"),
      )
    }
  }

  fun parseActivities(root: JsonElement): List<ActivityEntryItem> {
    val obj = root as? JsonObject ?: return emptyList()
    val out = mutableListOf<ActivityEntryItem>()
    val days = obj.arr("days") ?: return emptyList()
    for (dayEl in days) {
      val day = dayEl as? JsonObject ?: continue
      val date = day.str("date", "local_date") ?: ""
      val acts = day.arr("activities") ?: continue
      for (aEl in acts) {
        val a = aEl as? JsonObject ?: continue
        out.add(
          ActivityEntryItem(
            id = a.str("id", "activity_id") ?: "${date}_${out.size}",
            title = stripIsolates(a.str("title", "summary", "text") ?: "Activity"),
            date = date,
            status = a.str("status", "kind") ?: "",
          )
        )
      }
    }
    return out
  }

  fun parseApprovals(root: JsonElement): List<ApprovalItem> {
    val obj = root as? JsonObject ?: return emptyList()
    val arr = obj.arr("approvals") ?: obj.arr("items") ?: return emptyList()
    return arr.mapNotNull { el ->
      val a = el as? JsonObject ?: return@mapNotNull null
      val id = a.str("approval_id", "id") ?: return@mapNotNull null
      ApprovalItem(
        approvalId = id,
        title = stripIsolates(a.str("title", "action", "tool_name") ?: "Approval request"),
        summary = stripIsolates(a.str("summary", "description", "reason") ?: ""),
        connector = a.str("connector", "connector_id"),
      )
    }
  }

  fun parseConnectors(root: JsonElement): List<ConnectorItem> {
    val obj = root as? JsonObject ?: return emptyList()
    val arr = obj.arr("connectors") ?: return emptyList()
    return arr.mapNotNull { el ->
      val c = el as? JsonObject ?: return@mapNotNull null
      val id = c.str("id") ?: return@mapNotNull null
      ConnectorItem(
        id = id,
        name = stripIsolates(c.str("name") ?: id),
        description = stripIsolates(c.str("description") ?: ""),
        state = c.str("state") ?: "disconnected",
        needsReauth = c.bool("needs_reauth") == true,
      )
    }
  }

  fun parseChannels(root: JsonElement): List<ChannelStatusItem> {
    val obj = root as? JsonObject ?: return emptyList()
    val arr = obj.arr("channels")
    if (arr != null) {
      return arr.mapNotNull { el ->
        val c = el as? JsonObject ?: return@mapNotNull null
        val id = c.str("id", "channel", "name") ?: return@mapNotNull null
        ChannelStatusItem(
          id = id,
          name = id.replaceFirstChar { it.uppercase() },
          connected = c.bool("connected", "linked", "enabled") == true ||
            c.str("status") in listOf("connected", "linked", "active"),
          detail = c.str("status", "state", "handle") ?: "",
        )
      }
    }
    // Object keyed by channel name e.g. {"whatsapp": {"connected": ...}}
    return obj.entries.mapNotNull { (key, value) ->
      val sub = value as? JsonObject ?: return@mapNotNull null
      ChannelStatusItem(
        id = key,
        name = key.replaceFirstChar { it.uppercase() },
        connected = sub.bool("connected", "linked", "enabled") == true ||
          sub.str("status") in listOf("connected", "linked", "active"),
        detail = sub.str("status", "state", "phone_number") ?: "",
      )
    }
  }
}
