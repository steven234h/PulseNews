package com.pulse.news.data.media

import com.pulse.news.domain.model.NewsMedia
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaMetadataExtractorTest {

    private val extractor: MediaMetadataExtractor = JsoupMediaMetadataExtractor(OkHttpClient())

    @Test
    fun `extracts direct mp4 stream and poster cover into Video media`() {
        val html = """
            <html>
              <head>
                <meta property="og:image" content="//img.example.com/poster.jpg" />
              </head>
              <body>
                <script>
                  so.addVariable("vInfo", "http://poss-videocloud.cns.com.cn/oss/2026/12/09/demo.mp4");
                </script>
              </body>
            </html>
        """.trimIndent()

        val media = extractor.extractFromHtml("https://www.chinanews.com.cn/shipin/1.shtml", html)
        assertTrue(media is NewsMedia.Video)
        val video = media as NewsMedia.Video
        assertEquals("https://poss-videocloud.cns.com.cn/oss/2026/12/09/demo.mp4", video.videoUrl)
        assertEquals("https://img.example.com/poster.jpg", video.coverImageUrl)
        assertTrue(video.isDirectStream)
    }

    @Test
    fun `extracts og video player page as web fallback Video when not direct stream`() {
        val html = """
            <html>
              <head>
                <meta property="og:video:secure_url" content="https://player.example.com/embed/12345" />
                <meta property="og:image" content="https://cdn.example.com/thumb.png" />
              </head>
              <body></body>
            </html>
        """.trimIndent()

        val media = extractor.extractFromHtml("https://news.example.com/post/1", html)
        assertTrue(media is NewsMedia.Video)
        val video = media as NewsMedia.Video
        assertEquals("https://player.example.com/embed/12345", video.videoUrl)
        assertEquals("https://cdn.example.com/thumb.png", video.coverImageUrl)
        assertFalse(video.isDirectStream)
    }

    @Test
    fun `extracts three body images into ThreeImages while filtering logos and icons`() {
        val html = """
            <html>
              <head>
                <meta property="og:image" content="https://cdn.example.com/hero.jpg" />
              </head>
              <body>
                <article>
                  <img src="https://cdn.example.com/site-logo.png" />
                  <img data-original="https://cdn.example.com/photo1.jpg" />
                  <img src="//cdn.example.com/photo2.jpg" />
                  <img src="/assets/icon_share.png" />
                  <img src="https://cdn.example.com/photo3.jpg" />
                </article>
              </body>
            </html>
        """.trimIndent()

        val media = extractor.extractFromHtml("https://news.example.com/story/9", html)
        assertTrue(media is NewsMedia.ThreeImages)
        val three = media as NewsMedia.ThreeImages
        assertEquals(3, three.imageUrls.size)
        assertTrue(three.imageUrls.none { it.contains("logo") || it.contains("icon") })
    }
}
