package com.biritbox.tv.update

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateManifestTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesVersionJson() {
        val manifest = json.decodeFromString<UpdateManifest>(
            """
            {
              "versionCode": 2,
              "versionName": "0.1.1",
              "apk": "BiritBox-0.1.1.apk",
              "sha256": "abc123",
              "sizeBytes": 46312111,
              "notes": "In-app updates",
              "publishedAt": "2026-12-14T00:00:00Z"
            }
            """.trimIndent(),
        )

        assertEquals(2, manifest.versionCode)
        assertEquals("0.1.1", manifest.versionName)
        assertEquals("BiritBox-0.1.1.apk", manifest.apk)
        assertEquals("abc123", manifest.sha256)
        assertEquals(46_312_111L, manifest.sizeBytes)
        assertEquals("In-app updates", manifest.notes)
    }

    @Test
    fun optionalFieldsDefaultToNull() {
        val manifest = json.decodeFromString<UpdateManifest>(
            """{"versionCode":3,"versionName":"0.1.2","apk":"app.apk"}""",
        )

        assertEquals(3, manifest.versionCode)
        assertNull(manifest.sha256)
        assertNull(manifest.sizeBytes)
        assertNull(manifest.notes)
    }
}
