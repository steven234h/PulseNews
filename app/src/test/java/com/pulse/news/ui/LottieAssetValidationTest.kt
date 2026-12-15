package com.pulse.news.ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LottieAssetValidationTest {

    @Test
    fun `all raw lottie json assets are valid Bodymovin animations`() {
        val rawDir = File("src/main/res/raw").let {
            if (it.exists()) it else File("app/src/main/res/raw")
        }
        assertTrue("Expected res/raw directory to exist at ${rawDir.absolutePath}", rawDir.exists())

        val expectedFiles = listOf(
            "lottie_pull_refresh.json",
            "lottie_favorite_burst.json",
            "lottie_radar_scan.json",
            "lottie_empty_state.json"
        )

        for (fileName in expectedFiles) {
            val file = File(rawDir, fileName)
            assertTrue("Missing Lottie asset: $fileName", file.exists())
            val obj = Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
            assertTrue("$fileName missing version 'v'", obj.containsKey("v"))
            assertTrue("$fileName missing layers", obj["layers"]?.jsonArray?.isNotEmpty() == true)
            assertTrue("$fileName invalid frame rate", (obj["fr"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0) > 0)
        }
    }
}
