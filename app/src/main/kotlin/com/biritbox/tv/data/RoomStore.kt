package com.biritbox.tv.data

interface RoomStore {
    fun load(): PersistedRoom?
    fun save(room: PersistedRoom)
}
