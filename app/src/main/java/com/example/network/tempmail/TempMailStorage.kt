package com.example.network.tempmail

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class TempMailStorage(context: Context) {

  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    isLenient = true
  }

  fun loadSnapshot(): TempMailStoreSnapshot {
    val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return TempMailStoreSnapshot()
    return runCatching { json.decodeFromString<TempMailStoreSnapshot>(raw) }
      .getOrDefault(TempMailStoreSnapshot())
  }

  fun saveSnapshot(snapshot: TempMailStoreSnapshot) {
    val encoded = json.encodeToString(snapshot)
    prefs.edit().putString(KEY_SNAPSHOT, encoded).apply()
  }

  companion object {
    private const val PREFS_NAME = "temp_mail_local_store"
    private const val KEY_SNAPSHOT = "store_snapshot_v1"
  }
}
