package com.example.network

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

@Serializable
data class StoredCookie(
  val name: String,
  val value: String,
  val domain: String,
  val path: String,
  val expiresAt: Long,
  val secure: Boolean,
  val httpOnly: Boolean,
  val hostOnly: Boolean,
  val persistent: Boolean,
  val updatedAt: Long = System.currentTimeMillis(),
) {
  fun toOkHttpCookie(): Cookie {
    val builder =
      Cookie.Builder()
        .name(name)
        .value(value)
        .path(path)
        .expiresAt(expiresAt)

    if (hostOnly) {
      builder.hostOnlyDomain(domain)
    } else {
      builder.domain(domain)
    }
    if (secure) builder.secure()
    if (httpOnly) builder.httpOnly()
    return builder.build()
  }

  val key: String
    get() = "$domain|$path|$name"

  val isExpired: Boolean
    get() = persistent && expiresAt <= System.currentTimeMillis()
}

class PersistentCookieJar(context: Context) : CookieJar {

  private val prefs =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  private val lock = Any()
  private val cookieMap = linkedMapOf<String, StoredCookie>()

  private val _cookies = MutableStateFlow<List<StoredCookie>>(emptyList())
  val cookies: StateFlow<List<StoredCookie>> = _cookies.asStateFlow()

  init {
    loadFromDisk()
  }

  override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
    if (cookies.isEmpty()) return
    val now = System.currentTimeMillis()
    synchronized(lock) {
      for (cookie in cookies) {
        val stored =
          StoredCookie(
            name = cookie.name,
            value = cookie.value,
            domain = cookie.domain,
            path = cookie.path,
            expiresAt = cookie.expiresAt,
            secure = cookie.secure,
            httpOnly = cookie.httpOnly,
            hostOnly = cookie.hostOnly,
            persistent = cookie.persistent,
            updatedAt = now,
          )
        if (cookie.expiresAt <= now || cookie.value.isBlank() || cookie.value == "deleted") {
          cookieMap.remove(stored.key)
        } else {
          cookieMap[stored.key] = stored
        }
      }
      persistAndEmitLocked()
    }
  }

  fun removeCookiesByName(name: String, domainFilter: String? = null) {
    synchronized(lock) {
      val iterator = cookieMap.entries.iterator()
      var changed = false
      while (iterator.hasNext()) {
        val stored = iterator.next().value
        if (stored.name == name && (domainFilter == null || stored.domain.contains(domainFilter, ignoreCase = true))) {
          iterator.remove()
          changed = true
        }
      }
      if (changed) {
        persistAndEmitLocked()
      }
    }
  }

  override fun loadForRequest(url: HttpUrl): List<Cookie> {
    val now = System.currentTimeMillis()
    val matching = mutableListOf<Cookie>()
    var removedAny = false

    synchronized(lock) {
      val iterator = cookieMap.entries.iterator()
      while (iterator.hasNext()) {
        val entry = iterator.next()
        val stored = entry.value
        if (stored.persistent && stored.expiresAt <= now) {
          iterator.remove()
          removedAny = true
          continue
        }
        val okCookie = stored.toOkHttpCookie()
        if (okCookie.matches(url)) {
          matching.add(okCookie)
        }
      }
      if (removedAny) {
        persistAndEmitLocked()
      }
    }
    return matching
  }

  fun getCookieValue(name: String, domainFilter: String? = null): String? {
    synchronized(lock) {
      return cookieMap.values
        .filter { stored ->
          stored.name == name &&
            !stored.isExpired &&
            (domainFilter == null || stored.domain.contains(domainFilter, ignoreCase = true))
        }
        .maxByOrNull { it.updatedAt }
        ?.value
    }
  }

  fun getAllCookiesSnapshot(): List<StoredCookie> {
    synchronized(lock) {
      return cookieMap.values.sortedWith(
        compareBy<StoredCookie> { it.domain }.thenBy { it.name }
      )
    }
  }

  fun importRawCookieHeader(domain: String, rawHeader: String) {
    if (rawHeader.isBlank()) return
    val now = System.currentTimeMillis()
    val futureExpiry = now + 30L * 24L * 60L * 60L * 1000L
    val pairs =
      rawHeader.split(";").mapNotNull { part ->
        val idx = part.indexOf('=')
        if (idx <= 0) return@mapNotNull null
        val name = part.substring(0, idx).trim()
        val value = part.substring(idx + 1).trim()
        if (name.isBlank() || value == "deleted") return@mapNotNull null
        name to value
      }
    if (pairs.isEmpty()) return

    synchronized(lock) {
      for ((name, value) in pairs) {
        val isHostCookie = name.startsWith("__Host-")
        val normalizedDomain = if (isHostCookie) domain.trimStart('.') else domain.trimStart('.')
        val stored =
          StoredCookie(
            name = name,
            value = value,
            domain = normalizedDomain,
            path = "/",
            expiresAt = futureExpiry,
            secure = true,
            httpOnly = false,
            hostOnly = isHostCookie,
            persistent = true,
            updatedAt = now,
          )
        cookieMap[stored.key] = stored
      }
      persistAndEmitLocked()
    }
  }

  fun clearAll() {
    synchronized(lock) {
      cookieMap.clear()
      prefs.edit().remove(KEY_COOKIES).apply()
      _cookies.value = emptyList()
    }
  }

  private fun loadFromDisk() {
    val raw = prefs.getString(KEY_COOKIES, null) ?: return
    val loaded =
      runCatching { json.decodeFromString<List<StoredCookie>>(raw) }.getOrNull() ?: return
    val now = System.currentTimeMillis()
    synchronized(lock) {
      cookieMap.clear()
      for (item in loaded) {
        if (!(item.persistent && item.expiresAt <= now)) {
          cookieMap[item.key] = item
        }
      }
      _cookies.value =
        cookieMap.values.sortedWith(compareBy<StoredCookie> { it.domain }.thenBy { it.name })
    }
  }

  private fun persistAndEmitLocked() {
    val list = cookieMap.values.sortedWith(compareBy<StoredCookie> { it.domain }.thenBy { it.name })
    prefs.edit().putString(KEY_COOKIES, json.encodeToString(list)).apply()
    _cookies.value = list
  }

  companion object {
    private const val PREFS_NAME = "muse_auth_persistent_cookies"
    private const val KEY_COOKIES = "cookies_json"
  }
}
