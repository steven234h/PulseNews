package com.pulse.news.data.translation

import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import com.pulse.news.domain.model.NewsMedia
import com.pulse.news.domain.model.OptionalApiKeys
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.atomic.AtomicInteger

class NewsTranslatorTest {

    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()

    @Test
    fun `isMostlyEnglish accurately distinguishes English headlines from Chinese headlines`() {
        val translator = YoudaoAndMyMemoryNewsTranslator(client)
        assertTrue(translator.isMostlyEnglish("OpenAI announces next-gen reasoning model for developers"))
        assertFalse(translator.isMostlyEnglish("OpenAI 发布全新推理模型与开发者工具"))
        assertFalse(translator.isMostlyEnglish("通义千问 Qwen3 开源模型正式上线"))
    }

    @Test
    fun `batch translation translates articles to Chinese while preserving original English`() = runBlocking {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)

        val youdaoHtml = """
            <html><body>
              <ul id="translateResult">
                <li>OpenAI 发布新一代推理芯片
深入解析新一代人工智能算力架构</li>
              </ul>
            </body></html>
        """.trimIndent()
        server.enqueue(MockResponse().setBody(youdaoHtml).setResponseCode(200))

        try {
            val translator = YoudaoAndMyMemoryNewsTranslator(
                okHttpClient = client,
                youdaoUrl = "http://127.0.0.1:${server.port}/translate",
                myMemoryUrl = "http://127.0.0.1:${server.port}/mymemory"
            )

            val articles = listOf(
                NewsArticle(
                    id = "1",
                    title = "OpenAI unveils next-gen reasoning chip",
                    summary = "Deep dive into next-gen AI compute architecture",
                    sourceName = "OpenAI",
                    publishedAtMillis = 1_796_900_000_000L,
                    articleUrl = "https://openai.com/news/1",
                    domainTag = NewsDomain.TECH_AI,
                    media = NewsMedia.TextOnly
                )
            )

            val translated = translator.translateArticlesToChinese(articles)
            assertEquals(1, translated.size)
            val first = translated.first()
            assertEquals("OpenAI 发布新一代推理芯片", first.title)
            assertEquals("深入解析新一代人工智能算力架构", first.summary)
            assertEquals("OpenAI unveils next-gen reasoning chip", first.originalTitle)
            assertEquals("Deep dive into next-gen AI compute architecture", first.originalSummary)
            assertTrue(first.isTranslated)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `falls back to MyMemory when Youdao fails and translates Chinese search keyword to English`() = runBlocking {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)

        // 1) Batch Youdao fails 500
        server.enqueue(MockResponse().setResponseCode(500))
        // 2) Single Youdao fallback fails 500
        server.enqueue(MockResponse().setResponseCode(500))
        // 3) MyMemory JSON succeeds
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"responseData":{"translatedText":"英伟达推出新芯片"}}""")
        )
        // 4) ZH->EN keyword translation via Youdao succeeds
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""<ul id="translateResult"><li>Nvidia artificial intelligence</li></ul>""")
        )

        try {
            val translator = YoudaoAndMyMemoryNewsTranslator(
                okHttpClient = client,
                youdaoUrl = "http://127.0.0.1:${server.port}/translate",
                myMemoryUrl = "http://127.0.0.1:${server.port}/mymemory"
            )

            val zh = translator.translateToChinese("NVIDIA launches new AI chip")
            assertEquals("英伟达推出新芯片", zh)

            val enKeyword = translator.translateChineseKeywordToEnglish("英伟达 人工智能")
            assertEquals("Nvidia artificial intelligence", enKeyword)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `multi-engine parses Google GTX batch JSON array preserving embedded newlines`() = runBlocking {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""["OpenAI 发布新一代推理芯片","深入解析\n下一代人工智能算力架构"]""")
        )

        try {
            val translator = MultiEngineNewsTranslator(
                okHttpClient = client,
                googleGtxUrl = "http://127.0.0.1:${server.port}/translate_a/t",
                googleMirrorUrl = "http://127.0.0.1:${server.port}/mirror_a/t",
                bingTranslatorPageUrl = "http://127.0.0.1:${server.port}/translator",
                youdaoUrl = "http://127.0.0.1:${server.port}/youdao",
                myMemoryUrl = "http://127.0.0.1:${server.port}/mymemory"
            )

            val articles = listOf(
                NewsArticle(
                    id = "g-1",
                    title = "OpenAI unveils next-gen reasoning chip",
                    summary = "Deep dive into next-gen AI compute architecture",
                    sourceName = "OpenAI",
                    publishedAtMillis = 1_796_900_000_000L,
                    articleUrl = "https://openai.com/news/1",
                    domainTag = NewsDomain.TECH_AI,
                    media = NewsMedia.TextOnly
                )
            )

            val translated = translator.translateArticlesToChinese(articles)
            val first = translated.first()
            assertEquals("OpenAI 发布新一代推理芯片", first.title)
            assertEquals("深入解析\n下一代人工智能算力架构", first.summary)
            assertEquals("OpenAI unveils next-gen reasoning chip", first.originalTitle)
            assertTrue(first.isTranslated)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `multi-engine fails over to Bing Web LLM translator with circuit breaker when Google returns 429`() = runBlocking {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val googleHits = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/translate_a/t") || path.startsWith("/mirror_a/t") -> {
                        googleHits.incrementAndGet()
                        MockResponse().setResponseCode(429)
                    }

                    path.startsWith("/translator") -> {
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Set-Cookie", "MUID=test123; Path=/")
                            .setBody(
                                """<html><script>IG:"IG9988";var params_AbusePreventionHelper = [1796912,"TOK_ABC",3600000];</script><div data-iid="translator.5024"></div></html>"""
                            )
                    }

                    path.startsWith("/ttranslatev3") -> {
                        val reqBody = request.body.readUtf8()
                        return if (reqBody.contains("to=en")) {
                            MockResponse()
                                .setResponseCode(200)
                                .setBody("""[{"translations":[{"text":"Artificial intelligence chip"}]}]""")
                        } else {
                            MockResponse()
                                .setResponseCode(200)
                                .setBody("""[{"translations":[{"text":"OpenAI 发布推理模型\n===991===\n英伟达推出新架构"}]}]""")
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        try {
            var now = 1_000_000L
            val translator = MultiEngineNewsTranslator(
                okHttpClient = client,
                googleGtxUrl = "http://127.0.0.1:${server.port}/translate_a/t",
                googleMirrorUrl = "http://127.0.0.1:${server.port}/mirror_a/t",
                bingTranslatorPageUrl = "http://127.0.0.1:${server.port}/translator",
                youdaoUrl = "http://127.0.0.1:${server.port}/youdao",
                myMemoryUrl = "http://127.0.0.1:${server.port}/mymemory",
                clockMillis = { now }
            )

            val batch = translator.translateBatchToChinese(
                listOf("OpenAI releases reasoning model", "NVIDIA unveils new architecture")
            )
            assertEquals(listOf("OpenAI 发布推理模型", "英伟达推出新架构"), batch)
            assertEquals(2, googleHits.get())

            // Second call within 90s cooldown must skip Google completely and go straight to cached Bing session
            val enKeyword = translator.translateChineseKeywordToEnglish("人工智能芯片")
            assertEquals("Artificial intelligence chip", enKeyword)
            assertEquals(2, googleHits.get())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `multi-engine uses configured OpenAI-compatible LLM first and cleans AI terminology on zero-key engines`() = runBlocking {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/v1/chat/completions") -> {
                        val contentJson = "```json\n[\"OpenAI 发布全新智能体开发套件\", \"Hugging Face 开源最新微调工具链\"]\n```"
                        val escaped = kotlinx.serialization.json.JsonPrimitive(contentJson).toString()
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""{"choices":[{"message":{"role":"assistant","content":$escaped}}]}""")
                    }

                    path.startsWith("/translate_a/t") -> {
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""["拥抱脸发布全新人工智能代理商框架"]""")
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        try {
            val llmTranslator = MultiEngineNewsTranslator(
                okHttpClient = client,
                googleGtxUrl = "http://127.0.0.1:${server.port}/translate_a/t",
                googleMirrorUrl = "http://127.0.0.1:${server.port}/mirror_a/t",
                bingTranslatorPageUrl = "http://127.0.0.1:${server.port}/translator",
                youdaoUrl = "http://127.0.0.1:${server.port}/youdao",
                myMemoryUrl = "http://127.0.0.1:${server.port}/mymemory",
                optionalApiKeysFlow = flowOf(
                    OptionalApiKeys(
                        llmApiBaseUrl = "http://127.0.0.1:${server.port}/v1",
                        llmApiKey = "sk-test-llm-key",
                        llmModelName = "Qwen/Qwen2.5-7B-Instruct"
                    )
                )
            )
            val llmOut = llmTranslator.translateBatchToChinese(
                listOf("OpenAI releases new Agent SDK", "Hugging Face open-sources fine-tuning toolkit")
            )
            assertEquals(
                listOf("OpenAI 发布全新智能体开发套件", "Hugging Face 开源最新微调工具链"),
                llmOut
            )

            // Zero-key translator polishes machine mistranslations like "拥抱脸" / "代理商"
            val zeroKeyTranslator = MultiEngineNewsTranslator(
                okHttpClient = client,
                googleGtxUrl = "http://127.0.0.1:${server.port}/translate_a/t",
                googleMirrorUrl = "http://127.0.0.1:${server.port}/mirror_a/t",
                bingTranslatorPageUrl = "http://127.0.0.1:${server.port}/translator",
                youdaoUrl = "http://127.0.0.1:${server.port}/youdao",
                myMemoryUrl = "http://127.0.0.1:${server.port}/mymemory"
            )
            val polished = zeroKeyTranslator.translateToChinese("Hugging Face releases new AI agent framework")
            assertEquals("Hugging Face发布全新人工智能智能体框架", polished)
        } finally {
            server.shutdown()
        }
    }
}
