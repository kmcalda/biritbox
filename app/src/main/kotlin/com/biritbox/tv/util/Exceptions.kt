package com.biritbox.tv.util

class BiritBoxException(
    override val message: String,
    val code: Int = 400,
) : RuntimeException(message)

class RoomCodeMismatchException : RuntimeException("Room code does not match the active room")
