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
    val points: Int = value * 1_000,
    val pitch: Int = value,
    val timing: Int = value,
    val power: Int = value,
    val bonus: Int = 0,
)

data class HostUiState(
    val phase: HostPhase = HostPhase.PLAYBACK,
    val score: ScoreResult? = null,
    val seconds: Int = 0,
    val maxSeconds: Int = 0,
)
