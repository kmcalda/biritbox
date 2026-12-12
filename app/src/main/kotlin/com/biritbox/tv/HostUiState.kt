package com.biritbox.tv

enum class HostPhase {
    PLAYBACK,
    SCORE,
    NEXT,
}

data class ScoreResult(
    val title: String,
    val channel: String,
    val addedBy: String,
    val value: Int,
)

data class HostUiState(
    val phase: HostPhase = HostPhase.PLAYBACK,
    val score: ScoreResult? = null,
    val seconds: Int = 0,
    val maxSeconds: Int = 0,
)
