package com.biritbox.tv.data

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class RoomRepository(context: Context) : RoomStore {
    private val prefs = context.getSharedPreferences("biritbox_room", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun load(): PersistedRoom? {
        val raw = prefs.getString(KEY_ROOM, null) ?: return null
        return runCatching { json.decodeFromString<PersistedRoom>(raw) }.getOrNull()
    }

    override fun save(room: PersistedRoom) {
        prefs.edit().putString(KEY_ROOM, json.encodeToString(room)).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_ROOM).apply()
    }

    private companion object {
        const val KEY_ROOM = "room"
    }
}
