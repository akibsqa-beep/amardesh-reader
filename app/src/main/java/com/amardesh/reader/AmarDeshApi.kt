package com.amardesh.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI

object AmarDeshApi {

    const val BASE_ORIGIN = "https://www.dailyamardesh.com"

    val CATEGORIES = listOf(
        NewsCategory("সর্বশেষ", BASE_ORIGIN),
        NewsCategory("জাতীয়", "$BASE_ORIGIN/national"),
        NewsCategory("রাজনীতি", "$BASE_ORIGIN/politics"),
        NewsCategory("আন্তর্জাতিক", "$BASE_ORIGIN/world"),
        NewsCategory("অর্থনীতি", "$BASE_ORIGIN/business"),
        NewsCategory("খেলা", "$BASE_ORIGIN/sports"),
        NewsCategory("মতামত", "$BASE_ORIGIN/opinion")
    )

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val feedCache = HashMap<String, List<NewsItem>>(12)
    private val articleCache = HashMap<String, ArticleData>(32)

    private fun fetchDoc(url: String): Document {
        return Jsoup.connect(url)
            .userAgent(USER_AGENT)
            .header("Accept-Language", "bn-BD,bn;q=0.9,en;q=0.8")
            .timeout(15_000)
            .get()
    }

    private fun normalizeUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.startsWith("javascript:") || trimmed.startsWith("#") || trimmed.startsWith("mailto:")) {
            return null
        }
        return try {
            val resolved = URI(BASE_ORIGIN).resolve(trimmed).toString()
            if (resolved.contains("dailyamardesh.com")) {
                resolved.replace("http://", "https://").substringBefore("#")
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun clean(text: String): String =
        text.replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()

    suspend fun fetchFeed(categoryUrl: String, forceRefresh: Boolean = false): List<NewsItem> =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                feedCache[categoryUrl]?.let { return@withContext it }
            }
            val doc = fetchDoc(categoryUrl)
            // Strip ALL media/ad elements before parsing
            doc.select("img, picture, figure, iframe, video, audio, svg, script, style, ins, .ad, .ads, .advertisement")
                .remove()

            val seen = mutableSetOf<String>()
            val items = mutableListOf<NewsItem>()

            doc.select("a[href]").forEach { a ->
                val url = normalizeUrl(a.attr("href")) ?: return@forEach
                if (url == BASE_ORIGIN || url == "$BASE_ORIGIN/" || url == categoryUrl) return@forEach
                // Keep article-like links (skip short nav links)
                if (CATEGORIES.any { it.url.trimEnd('/') == url.trimEnd('/') }) return@forEach

                val titleRaw = clean(a.selectFirst("h1, h2, h3, h4")?.text() ?: a.text())
                if (titleRaw.length < 16) return@forEach
                if (!seen.add(url)) return@forEach

                val container = a.closest("article, div")
                val excerpt = clean(container?.selectFirst("p")?.text() ?: "")
                    .take(180)
                    .takeIf { it.isNotBlank() && it != titleRaw && it.length > 25 }

                items.add(NewsItem(title = titleRaw, url = url, excerpt = excerpt))
            }

            val result = items.take(40)
            feedCache[categoryUrl] = result
            result
        }

    suspend fun fetchArticle(url: String): ArticleData = withContext(Dispatchers.IO) {
        articleCache[url]?.let { return@withContext it }
        val doc = fetchDoc(url)

        val title = clean(
            doc.selectFirst("h1")?.text() ?: doc.title().substringBefore("|").trim()
        )
        val section = clean(doc.selectFirst(".breadcrumb a:last-child, .category, nav a:last-child")?.text() ?: "")
            .takeIf { it.isNotBlank() && it.length < 30 }

        val root = doc.selectFirst("article, main, .news-details, .details-content, .content") ?: doc.body()

        // STRICT zero-image, zero-video, zero-ad stripping
        root.select(
            "img, picture, source, figure, figcaption, iframe, video, audio, canvas, svg, " +
                "script, style, noscript, form, ins, aside, header, footer, nav, " +
                ".ad, .ads, .advertisement, .share, .social, .related, .comments, .breadcrumb"
        ).remove()

        // Keep only clean text-bearing elements
        val paragraphs = root.select("p, h2, h3, h4, blockquote, ul, ol")
        val bodyHtml = if (paragraphs.isNotEmpty()) {
            paragraphs.joinToString("\n") { el ->
                val txt = clean(el.text())
                if (txt.isBlank()) "" else "<${el.tagName()}>$txt</${el.tagName()}>"
            }
        } else {
            "<p>${clean(root.text())}</p>"
        }

        val data = ArticleData(
            url = url,
            title = title.ifBlank { "আমার দেশ" },
            section = section,
            bodyHtml = bodyHtml
        )
        if (articleCache.size >= 40) articleCache.clear()
        articleCache[url] = data
        data
    }
}
