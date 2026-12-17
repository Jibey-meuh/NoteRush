package com.noterush.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiModelTest {
    private val groq = listOf("whisper-large-v3", "openai/gpt-oss-20b", "openai/gpt-oss-120b", "qwen/qwen3.8-27b",
        "openai/gpt-oss-safeguard-20b", "groq/compound", "canopylabs/orpheus-v1-english")

    @Test fun picksBigTextModel() = assertEquals("openai/gpt-oss-120b", AiClient.pickModel(groq, needsVision = false))

    @Test fun picksVisionModel() = assertEquals("qwen/qwen3.8-27b", AiClient.pickModel(groq, needsVision = true))

    @Test fun excludesTheRetiredOne() =
        assertEquals("qwen/qwen3.8-27b", AiClient.pickModel(groq, needsVision = false, exclude = "openai/gpt-oss-120b"))

    @Test fun noVisionModelMeansNull() = assertNull(AiClient.pickModel(listOf("openai/gpt-oss-120b"), needsVision = true))
}
