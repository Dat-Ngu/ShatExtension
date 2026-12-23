package eu.kanade.tachiyomi.extension.all.nhentai

import android.content.SharedPreferences
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class NHentai :
    KeiSource(),
    ConfigurableSource {

    private val nhLang = when (lang) {
        "en" -> "english"
        "ja" -> "japanese"
        "zh" -> "chinese"
        else -> ""
    }

    private val preferences: SharedPreferences by getPreferencesLazy()

    /**
     * Pins HTTP/1.1 because nhentai resets HTTP/2 image streams, and installs the retry interceptor
     * that honours the image-server preference and rotates mirrors on failure.
     */
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = protocols(listOf(Protocol.HTTP_1_1))
        .apply {
            interceptors().removeAll { it.javaClass.simpleName == "CloudflareInterceptor" }
        }
        .addInterceptor(CloudflareChallengeInterceptor(baseUrl) { headers["User-Agent"]!! })
        .addInterceptor(RetryInterceptor(forcedServer = { imageServer }))
        .rateLimit(3)

    private var displayFullTitle: Boolean = when (preferences.getString(TITLE_PREF, "full")) {
        "full" -> true
        else -> false
    }

    private val imageServer: String
        get() = preferences.getString(SERVER_PREF, "1") ?: "1"

    private val shortenTitleRegex = Regex("""(\[[^]]*]|[({][^)}]*[)}])""")
    private fun String.shortenTitle() = this.replace(shortenTitleRegex, "").trim()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = TITLE_PREF
            title = TITLE_PREF
            entries = arrayOf("Full Title", "Short Title")
            entryValues = arrayOf("full", "short")
            summary = "%s"
            setDefaultValue("full")

            setOnPreferenceChangeListener { _, newValue ->
                displayFullTitle = when (newValue) {
                    "full" -> true
                    else -> false
                }
                true
            }
        }.also(screen::addPreference)

        ListPreference(screen.context).apply {
            key = SERVER_PREF
            title = "Image server"
            entries = arrayOf("Auto (load-balanced)", "Server 1", "Server 2", "Server 3", "Server 4")
            entryValues = arrayOf("auto", "1", "2", "3", "4")
            summary = "Force a specific nhentai image server (i1-i4). Use this if your network/VPN " +
                "can only reach some servers; every page is mirrored on all of them, and the app " +
                "still auto-falls-back to the others on failure. Current: %s"
            setDefaultValue("1")
        }.also(screen::addPreference)
    }

    override val supportsLatest = true

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = if (nhLang.isBlank()) "$baseUrl/?page=$page" else "$baseUrl/language/$nhLang/?page=$page"
        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = if (nhLang.isBlank()) {
            "$baseUrl/search/?q=\"\"&sort=popular&page=$page"
        } else {
            "$baseUrl/language/$nhLang/popular?page=$page"
        }
        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun parseMangaList(document: Document): MangasPage = MangasPage(
        mangas = document.select("#content .container:not(.index-popular) .gallery").map { it.toSManga() },
        hasNextPage = document.selectFirst("#content > section.pagination > a.next") != null,
    )

    private fun Element.toSManga(): SManga = SManga(
        url = getUrlWithoutDomain(select("a").attr("href")),
        title = select("a > div").text().replace("\"", "").let {
            if (displayFullTitle) it.trim() else it.shortenTitle()
        },
        thumbnailUrl = selectFirst(".cover img")!!.let { img ->
            if (img.hasAttr("data-src")) img.attr("abs:data-src") else img.attr("abs:src")
        },
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val id = when {
            query.startsWith(PREFIX_ID_SEARCH) -> query.removePrefix(PREFIX_ID_SEARCH)
            query.toIntOrNull() != null -> query
            else -> null
        }
        if (id != null) {
            val document = client.get("$baseUrl/g/$id/", Fetch.DOCUMENT).asJsoup()
            return MangasPage(listOf(parseDetails(document, "/g/$id/")), false)
        }

        val url = searchUrl(page, query, filters)
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        if (url.toString().contains("/login/") && document.select(".fa-sign-in").isNotEmpty()) {
            throw Exception("Log in via WebView to view favorites")
        }
        return parseMangaList(document)
    }

    private fun searchUrl(page: Int, query: String, filters: FilterList): HttpUrl {
        val filterList = if (filters.isEmpty()) buildFilterList() else filters
        val nhLangSearch = if (nhLang.isBlank()) "" else "language:$nhLang "
        val advQuery = combineQuery(filterList)
        val favoriteFilter = filterList.findInstance<FavoriteFilter>()
        val offsetPage = filterList.findInstance<OffsetPageFilter>()?.state?.toIntOrNull()?.plus(page) ?: page

        return if (favoriteFilter?.state == true) {
            "$baseUrl/favorites/".toHttpUrl().newBuilder()
                .addQueryParameter("q", "$query $advQuery")
                .addQueryParameter("page", offsetPage.toString())
                .build()
        } else {
            "$baseUrl/search/".toHttpUrl().newBuilder()
                .addQueryParameter("q", "$query $nhLangSearch$advQuery".ifBlank { "\"\"" })
                .addQueryParameter("page", offsetPage.toString())
                .apply {
                    filterList.findInstance<SortFilter>()?.let { filter ->
                        addQueryParameter("sort", filter.toUriPart())
                    }
                }
                .build()
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.firstOrNull() != "g") return null
        val id = url.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        val document = client.get("$baseUrl/g/$id/", Fetch.DOCUMENT).asJsoup()
        return parseDetails(document, "/g/$id/")
    }

    private fun combineQuery(filters: FilterList): String = buildString {
        filters.filterIsInstance<AdvSearchEntryFilter>().forEach { filter ->
            filter.state.split(",")
                .map(String::trim)
                .filterNot(String::isBlank)
                .forEach { tag ->
                    val y = !(filter.name == "Pages" || filter.name == "Uploaded")
                    if (tag.startsWith("-")) append("-")
                    append(filter.name, ':')
                    if (y) append('"')
                    append(tag.removePrefix("-"))
                    if (y) append('"')
                    append(" ")
                }
        }
    }

    private fun Document.tagsByType(): Map<String, List<String>> = select("#tags .tag").groupBy(
        { it.attr("href").trim('/').substringBefore('/') },
        { it.selectFirst(".name")?.text().orEmpty().trim() },
    ).mapValues { entry -> entry.value.filter { it.isNotBlank() } }

    private fun parseDetails(document: Document, mangaUrl: String): SManga {
        if (document.selectFirst("#info") == null) document.assertGalleryLoaded()

        val tags = document.tagsByType()
        val englishTitle = document.selectFirst("#info h1")?.text().orEmpty()
        val japaneseTitle = document.selectFirst("#info h2")?.text().orEmpty()
        val prettyTitle = document.selectFirst("#info h1 .pretty")?.text()?.takeIf { it.isNotBlank() }
            ?: englishTitle.ifBlank { japaneseTitle }
        val artists = tags["artist"].orEmpty()
        val groups = tags["group"].orEmpty()
        val pageCount = document.select("#thumbnail-container .thumb-container").size
        val favorites = document.selectFirst("#favorite")?.text()
            ?.let { Regex("""[\d,]+""").find(it)?.value?.replace(",", "") }
            .orEmpty()

        return SManga(
            url = mangaUrl,
            title = if (displayFullTitle) {
                englishTitle.ifBlank { japaneseTitle }
            } else {
                prettyTitle.shortenTitle()
            },
            thumbnailUrl = document.selectFirst("#cover img")?.imageAttr(),
            status = SManga.Status.COMPLETED,
            artist = artists.joinToString(", "),
            author = groups.joinToString(", ").ifBlank { artists.joinToString(", ") },
            description = buildString {
                append("Full English and Japanese titles:\n")
                append(englishTitle.ifBlank { japaneseTitle }).append("\n")
                append(japaneseTitle).append("\n\n")
                if (pageCount > 0) append("Pages: ").append(pageCount).append("\n")
                if (favorites.isNotBlank()) append("Favorited by: ").append(favorites).append("\n")
                tags["category"]?.takeIf { it.isNotEmpty() }
                    ?.let { append("Categories: ").append(it.joinToString(", ")).append("\n") }
                tags["parody"]?.takeIf { it.isNotEmpty() }
                    ?.let { append("Parodies: ").append(it.joinToString(", ")).append("\n") }
                tags["character"]?.takeIf { it.isNotEmpty() }
                    ?.let { append("Characters: ").append(it.joinToString(", ")).append("\n") }
            },
            genres = tags["tag"].orEmpty(),
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
        )
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val galleryUrl = "$baseUrl${manga.url}".toHttpUrl()
        val document = client.get(galleryUrl, Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst("#info") == null) document.assertGalleryLoaded()
        return SMangaUpdate(
            manga = parseDetails(document, manga.url),
            chapters = listOf(parseChapter(document, galleryUrl.encodedPath)),
        )
    }

    private fun parseChapter(document: Document, chapterUrl: String): SChapter {
        val scanlator = document.tagsByType()["group"].orEmpty().joinToString(", ").ifBlank { null }
        return SChapter(
            url = chapterUrl,
            name = "Chapter",
            scanlators = listOfNotNull(scanlator),
            dateUpload = document.selectFirst("time[datetime]")?.attr("datetime").parseUploadDate(),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get("$baseUrl${chapter.url}", Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst("#info") == null) document.assertGalleryLoaded()
        val thumbnails = document.select("#thumbnail-container .thumb-container img")
        if (thumbnails.isEmpty()) document.assertGalleryLoaded()
        val server = imageServer
        return thumbnails.mapIndexed { i, img ->
            var imageUrl = img.imageAttr()
                .replaceFirst(Regex("""//t(\d*)\.nhentai\.net"""), "//i$1.nhentai.net")
                .replaceFirst(Regex("""/(\d+)t\.(\w+)(?:\.\w+)*(?:\?.*)?$"""), "/$1.$2")
            if (server != "auto") {
                imageUrl = imageUrl.replaceFirst(Regex("""//i\d*\.nhentai\.net"""), "//i$server.nhentai.net")
            }
            Page(i, imageUrl = imageUrl)
        }
    }

    private fun Element.imageAttr(): String = if (hasAttr("data-src")) attr("abs:data-src") else attr("abs:src")

    private fun String?.parseUploadDate(): Long {
        if (this.isNullOrBlank()) return 0L
        return UPLOAD_DATE_FORMAT.tryParseDateTime(
            substringBefore(".").substringBefore("+").trim(),
            ZoneOffset.UTC,
        )
    }

    /**
     * Distinguishes a Cloudflare block from a genuine page-format change so the error tells the user
     * which one happened.
     */
    private fun Document.assertGalleryLoaded(): Nothing {
        val pageTitle = title()
        val looksCloudflare = listOf("just a moment", "attention required", "cloudflare", "blocked")
            .any { pageTitle.contains(it, ignoreCase = true) } ||
            body()?.text().orEmpty().contains("you have been blocked", ignoreCase = true)
        throw Exception(
            if (looksCloudflare) {
                "Cloudflare is still blocking the app's request. Open this source in WebView to solve it, then retry."
            } else {
                "nhentai gallery data not found - the page format may have changed. Page title: \"$pageTitle\""
            },
        )
    }

    override fun getFilterList(data: JsonElement?): FilterList = buildFilterList()

    private fun buildFilterList(): FilterList = FilterList(
        Filter.Header("Separate tags with commas (,)"),
        Filter.Header("Prepend with dash (-) to exclude"),
        TagFilter(),
        CategoryFilter(),
        GroupFilter(),
        ArtistFilter(),
        ParodyFilter(),
        CharactersFilter(),
        Filter.Header("Uploaded valid units are h, d, w, m, y."),
        Filter.Header("example: (>20d)"),
        UploadedFilter(),
        Filter.Header("Filter by pages, for example: (>20)"),
        PagesFilter(),

        Filter.Separator(),
        SortFilter(),
        OffsetPageFilter(),
        Filter.Header("Sort is ignored if favorites only"),
        FavoriteFilter(),
    )

    class TagFilter : AdvSearchEntryFilter("Tags")
    class CategoryFilter : AdvSearchEntryFilter("Categories")
    class GroupFilter : AdvSearchEntryFilter("Groups")
    class ArtistFilter : AdvSearchEntryFilter("Artists")
    class ParodyFilter : AdvSearchEntryFilter("Parodies")
    class CharactersFilter : AdvSearchEntryFilter("Characters")
    class UploadedFilter : AdvSearchEntryFilter("Uploaded")
    class PagesFilter : AdvSearchEntryFilter("Pages")
    open class AdvSearchEntryFilter(name: String) : Filter.Text(name)

    class OffsetPageFilter : Filter.Text("Offset results by # pages")

    private class FavoriteFilter : Filter.CheckBox("Show favorites only", false)

    private class SortFilter :
        UriPartFilter(
            "Sort By",
            arrayOf(
                Pair("Popular: All Time", "popular"),
                Pair("Popular: Month", "popular-month"),
                Pair("Popular: Week", "popular-week"),
                Pair("Popular: Today", "popular-today"),
                Pair("Recent", "date"),
            ),
        )

    private open class UriPartFilter(displayName: String, val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
        fun toUriPart() = vals[state].second
    }

    private inline fun <reified T> Iterable<*>.findInstance() = find { it is T } as? T

    /**
     * Retries transient failures on idempotent GETs and pins or rotates nhentai image mirrors.
     *
     * Non-image requests retry 429 (honouring Retry-After) and connection drops. Image and thumbnail
     * requests are rewritten to the chosen mirror, or rotated across i1-i4 when on auto, preferring
     * the last working mirror. Image bodies are buffered so a mid-stream "unexpected end of stream"
     * also rotates instead of leaving a dead reader panel.
     */
    private class RetryInterceptor(
        private val forcedServer: () -> String,
        private val maxRetries: Int = 3,
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val match = IMAGE_HOST.matchEntire(request.url.host)
            return if (match != null) {
                interceptImage(chain, request, match.groupValues[1], match.groupValues[2])
            } else {
                interceptDefault(chain, request)
            }
        }

        private fun interceptImage(
            chain: Interceptor.Chain,
            request: Request,
            prefix: String,
            originalServer: String,
        ): Response {
            val forced = forcedServer()
            if (forced != "auto") {
                val pinnedReq = request.newBuilder()
                    .url(request.url.newBuilder().host("$prefix$forced.nhentai.net").build())
                    .build()
                var attempt = 0
                while (true) {
                    try {
                        val response = chain.proceed(pinnedReq)
                        if (response.code == 429 && attempt < maxRetries) {
                            val retryAfter = response.header("Retry-After")?.toLongOrNull()
                            response.close()
                            attempt++
                            sleepQuietly((retryAfter?.times(1000L) ?: 1500L).coerceAtMost(10_000L))
                            continue
                        }
                        if (!response.isSuccessful) return response
                        val body = response.body
                        val contentType = body.contentType()
                        val bytes = body.bytes()
                        return response.newBuilder()
                            .body(bytes.toResponseBody(contentType))
                            .build()
                    } catch (e: IOException) {
                        if (attempt >= maxRetries) throw e
                        attempt++
                        sleepQuietly(1000L * attempt)
                    }
                }
            }

            val servers = buildList {
                preferredServer?.let { add(it) }
                if (originalServer.isNotEmpty()) add(originalServer)
                addAll(SERVERS)
            }.distinct()

            var lastError: IOException? = null
            var lastResponse: Response? = null
            for (server in servers) {
                val url = request.url.newBuilder().host("$prefix$server.nhentai.net").build()
                try {
                    val response = chain.proceed(request.newBuilder().url(url).build())
                    if (!response.isSuccessful) {
                        lastResponse?.close()
                        lastResponse = response
                        if (response.code == 429) sleepQuietly(1500L)
                        continue
                    }
                    val body = response.body
                    val contentType = body.contentType()
                    val bytes = body.bytes()
                    preferredServer = server
                    lastResponse?.close()
                    return response.newBuilder()
                        .body(bytes.toResponseBody(contentType))
                        .build()
                } catch (e: IOException) {
                    lastError = e
                }
            }
            lastResponse?.let { return it }
            throw lastError ?: IOException("All nhentai image servers failed: ${request.url}")
        }

        private fun interceptDefault(chain: Interceptor.Chain, request: Request): Response {
            var attempt = 0
            while (true) {
                try {
                    val response = chain.proceed(request)
                    if (response.code == 429 && attempt < maxRetries) {
                        val retryAfter = response.header("Retry-After")?.toLongOrNull()
                        response.close()
                        attempt++
                        sleepQuietly((retryAfter?.times(1000L) ?: 1500L).coerceAtMost(10_000L))
                        continue
                    }
                    return response
                } catch (e: IOException) {
                    if (request.method != "GET" || attempt >= maxRetries) throw e
                    attempt++
                    sleepQuietly(1000L * attempt)
                }
            }
        }

        private fun sleepQuietly(ms: Long) {
            try {
                Thread.sleep(ms)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Interrupted during retry backoff", e)
            }
        }

        companion object {
            private val IMAGE_HOST = Regex("""([it])(\d*)\.nhentai\.net""")
            private val SERVERS = listOf("1", "2", "3", "4")

            @Volatile
            private var preferredServer: String? = null
        }
    }

    companion object {
        const val PREFIX_ID_SEARCH = "id:"
        private const val TITLE_PREF = "Display manga title as:"
        private const val SERVER_PREF = "image_server"

        private val UPLOAD_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
    }
}
