package com.ella.music.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppleMusicArtistWordmarkRepositoryTest {
    @Test
    fun expandsArtworkTemplateToNativePng() {
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music211/v4/example/2880x865bb.png",
            resolveAppleMusicArtworkUrl(
                template = "https://is1-ssl.mzstatic.com/image/thumb/Music211/v4/example/{w}x{h}bb.jpg",
                width = 2880,
                height = 865
            )
        )
    }

    @Test
    fun rewritesConcreteAppleSizeSuffixToPng() {
        assertEquals(
            "https://example.test/art/2880x865bb.png",
            resolveAppleMusicArtworkUrl(
                template = "https://example.test/art/2880x865bb.jpg",
                width = 2880,
                height = 865
            )
        )
    }

    @Test
    fun preservesQueryStringWhenExpandingTemplate() {
        assertEquals(
            "https://example.test/art/100x200bb.png?cc=us",
            resolveAppleMusicArtworkUrl(
                template = "https://example.test/art/{w}x{h}bb.jpg?cc=us",
                width = 100,
                height = 200
            )
        )
    }

    @Test
    fun selectsExactArtistWordmarkIgnoringCaseAndWhitespace() {
        val response = searchResponse(
            artistJson("nirvana", hasWordmark = true),
            artistJson("Nirvana Tribute", hasWordmark = true)
        )

        val selected = selectAppleMusicWordmarkArtist(response, "  NIRVANA  ")

        assertEquals(2880, selected?.width)
        assertEquals(865, selected?.height)
    }

    @Test
    fun doesNotSelectAWrongPartialArtistMatch() {
        val response = searchResponse(
            artistJson("Nirvana Tribute", hasWordmark = true)
        )

        assertNull(selectAppleMusicWordmarkArtist(response, "Nirvana"))
    }

    @Test
    fun ignoresCandidatesWithoutTrimmedColorLogo() {
        val response = searchResponse(
            artistJson("Nirvana", hasWordmark = false)
        )

        assertNull(selectAppleMusicWordmarkArtist(response, "Nirvana"))
    }

    private fun searchResponse(vararg artists: JSONObject): JSONObject =
        JSONObject().put(
            "results",
            JSONObject().put("artists", JSONObject().put("data", JSONArray().apply {
                artists.forEach(::put)
            }))
        )

    private fun artistJson(name: String, hasWordmark: Boolean): JSONObject {
        val attributes = JSONObject().put("name", name)
        if (hasWordmark) {
            attributes.put(
                "editorialArtwork",
                JSONObject().put(
                    "musicContentColorLogoTrimmed",
                    JSONObject()
                        .put("url", "https://example.test/{w}x{h}bb.jpg")
                        .put("width", 2880)
                        .put("height", 865)
                )
            )
        }
        return JSONObject().put("attributes", attributes)
    }
}
