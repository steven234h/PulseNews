package com.pulse.news.data.gateway

import com.pulse.news.data.gateway.adapter.AiDeveloperCommunityAdapter
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.Proxy

class AiDeveloperCommunityAdapterTest {

    @Test
    fun `parses Hacker News, Reddit, GitHub Trending, and Hugging Face Daily Papers`() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/hn/") -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "hits": [
                            {
                              "title": "Open-weights reasoning model benchmark",
                              "url": "https://example.com/hn-ai",
                              "objectID": "50833479",
                              "created_at_i": 1796876675,
                              "points": 240,
                              "num_comments": 88
                            }
                          ]
                        }
                        """.trimIndent()
                    )

                    path.startsWith("/reddit/") -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "data": {
                            "children": [
                              {
                                "data": {
                                  "title": "DeepSeek local quantization guide",
                                  "selftext": "Running 4-bit weights smoothly on consumer GPUs.",
                                  "url": "https://old.reddit.com/r/LocalLLaMA/comments/abc/guide/",
                                  "permalink": "/r/LocalLLaMA/comments/abc/guide/",
                                  "created_utc": 1796876000.0,
                                  "subreddit": "LocalLLaMA",
                                  "score": 512,
                                  "preview": {
                                    "images": [
                                      {"source": {"url": "https://preview.redd.it/demo.png?width=640&amp;auto=webp"}}
                                    ]
                                  }
                                }
                              }
                            ]
                          }
                        }
                        """.trimIndent()
                    )

                    path.startsWith("/github/trending") -> MockResponse().setResponseCode(200).setBody(
                        """
                        <html><body>
                          <article class="Box-row">
                            <h2 class="h3 lh-condensed"><a href="/deepseek-ai/DeepSeek-V3">deepseek-ai / DeepSeek-V3</a></h2>
                            <p>Efficient Mixture-of-Experts language model.</p>
                            <span itemprop="programmingLanguage">Python</span>
                            <span class="d-inline-block float-sm-right">1,250 stars today</span>
                          </article>
                        </body></html>
                        """.trimIndent()
                    )

                    path.startsWith("/hf/daily_papers") -> MockResponse().setResponseCode(200).setBody(
                        """
                        [
                          {
                            "title": "MaskWM: Object-Centric World Modeling",
                            "summary": "World model using mask-derived geometry.",
                            "thumbnail": "https://cdn-thumbnails.huggingface.co/social-thumbnails/papers/2612.07627.png",
                            "publishedAt": "2026-12-09T19:00:00.000Z",
                            "paper": {
                              "id": "2612.07627",
                              "ai_summary": "Introduces object-centric geometric world modeling.",
                              "upvotes": 42
                            }
                          }
                        ]
                        """.trimIndent()
                    )

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)

        try {
            val base = "http://127.0.0.1:${server.port}"
            val adapter = AiDeveloperCommunityAdapter(
                okHttpClient = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build(),
                hnBaseUrl = "$base/hn",
                redditBaseUrl = "$base/reddit",
                githubBaseUrl = "$base/github",
                githubApiBaseUrl = "$base/ghapi",
                huggingFaceApiBaseUrl = "$base/hf",
                googleNewsBaseUrl = "$base/gnews"
            )

            val hn = adapter.fetchHackerNewsHot()
            assertEquals(1, hn.size)
            assertEquals("Hacker News", hn.first().sourceName)

            val reddit = adapter.fetchRedditSubredditHot("LocalLLaMA")
            assertEquals(1, reddit.size)
            assertEquals("Reddit r/LocalLLaMA", reddit.first().sourceName)
            assertEquals("https://preview.redd.it/demo.png?width=640&auto=webp", reddit.first().imageUrls.first())

            val gh = adapter.fetchGitHubTrendingHot()
            assertEquals(1, gh.size)
            assertEquals("GitHub Trending", gh.first().sourceName)
            assertTrue(gh.first().imageUrls.first().contains("opengraph.githubassets.com/1/deepseek-ai/DeepSeek-V3"))

            val hf = adapter.fetchHuggingFacePapersHot()
            assertEquals(1, hf.size)
            assertEquals("Hugging Face", hf.first().sourceName)
            assertEquals("https://huggingface.co/papers/2612.07627", hf.first().articleUrl)
        } finally {
            server.shutdown()
        }
    }
}
