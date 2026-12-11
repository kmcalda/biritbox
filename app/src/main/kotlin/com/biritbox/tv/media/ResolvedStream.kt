package com.biritbox.tv.media

/** A direct/playable stream resolved for Media3. URLs are not signed after this point. */
data class ResolvedStream(
    val videoUrl: String,
    val audioUrl: String? = null,
    val videoMimeType: String? = null,
    val audioMimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
)
