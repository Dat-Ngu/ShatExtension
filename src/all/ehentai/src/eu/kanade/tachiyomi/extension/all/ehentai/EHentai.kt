package eu.kanade.tachiyomi.extension.all.ehentai

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.net.Uri
import android.webkit.CookieManager
import androidx.preference.CheckBoxPreference
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.Filter.CheckBox
import eu.kanade.tachiyomi.source.model.Filter.Select
import eu.kanade.tachiyomi.source.model.Filter.Text
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.call
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Document
import java.net.URLEncoder

@Source
abstract class EHentai :
    KeiSource(),
    ConfigurableSource {

    private val ehLang: String
        get() = EH_LANG_BY_LANG[lang] ?: lang

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val webViewCookieManager: CookieManager by lazy { CookieManager.getInstance() }
    private val memberId: String by lazy { getMemberIdPref() }
    private val passHash: String by lazy { getPassHashPref() }
    private val igneous: String by lazy { getIgneousPref() }
    private val forceEh: Boolean by lazy { getForceEhPref() }

    override val baseUrl: String
        get() = when {
            System.getenv("CI") == "true" -> "https://e-hentai.org"
            !forceEh && memberId.isNotEmpty() && passHash.isNotEmpty() -> "https://exhentai.org"
            else -> "https://e-hentai.org"
        }

    override val supportsLatest = true

    private var lastMangaId = ""

    private fun isLangNatural(): Boolean = lang !in listOf("none", "other")

    /**
     * Installs the no-cookies jar and the interceptor that sends the configured E-Hentai cookies
     * on every request, matching the legacy login behaviour.
     */
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        cookieJar(CookieJar.NO_COOKIES)
        addInterceptor { chain ->
            val newReq = chain
                .request()
                .newBuilder()
                .removeHeader("Cookie")
                .addHeader("Cookie", cookiesHeader)
                .build()
            chain.proceed(newReq)
        }
    }

    override fun Headers.Builder.configureHeaders(): Headers.Builder = add("Cookie", cookiesHeader)

    private fun parseListing(document: Document): MangasPage {
        val mangaElements = document.select("table.itg td.glname")
            .let { elements ->
                if (isLangNatural() && getEnforceLanguagePref()) {
                    elements.filter { element ->
                        element.select("div[title^=language]").firstOrNull()?.let { it.text() == ehLang } ?: true
                    }
                } else {
                    elements
                }
            }
        val parsedMangas: MutableList<SManga> = mutableListOf()
        for (i in mangaElements.indices) {
            val manga = mangaElements[i].let {
                val anchor = it.selectFirst("a")
                if (i == mangaElements.lastIndex) {
                    anchor?.attr("href")?.let { href -> lastMangaId = ExGalleryMetadata.galleryId(href) }
                }
                val thumbnail = it.parent()?.select(".glthumb img")?.first()
                SManga(
                    url = anchor?.attr("href")?.let(ExGalleryMetadata::normalizeUrl).orEmpty(),
                    title = anchor?.select(".glink")?.text().orEmpty(),
                    thumbnailUrl = thumbnail?.attr("data-src")?.nullIfBlank() ?: thumbnail?.attr("src"),
                )
            }
            parsedMangas.add(manga)
        }

        val hasNextPage = document.select("a#unext[href]").hasText()

        return MangasPage(parsedMangas, hasNextPage)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val request = if (isLangNatural()) {
            exGet("$baseUrl/?f_search=${languageTag()}&f_srdd=5&f_sr=on", page)
        } else {
            exGet(baseUrl, page)
        }
        return parseListing(client.call(request).asJsoup())
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseListing(client.call(exGet(baseUrl, page)).asJsoup())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.startsWith(PREFIX_ID_SEARCH)) {
            val id = query.removePrefix(PREFIX_ID_SEARCH)
            val response = client.call(exGet("$baseUrl/g/$id"))
            val details = parseDetails(response.asJsoup(), response.request.url.encodedPath)
            details.url = "/g/$id/"
            return MangasPage(listOf(details), false)
        }

        val activeFilters = if (filters.isEmpty()) buildFilterList() else filters
        val enforceLanguageFilter = activeFilters.find { it is EnforceLanguageFilter }?.state == true
        val uri = Uri.parse("$baseUrl$QUERY_PREFIX").buildUpon()
        var modifiedQuery = when {
            !isLangNatural() -> query
            query.isBlank() -> languageTag(enforceLanguageFilter)
            else -> languageTag(enforceLanguageFilter).let { if (it.isNotEmpty()) "$query,$it" else query }
        }
        activeFilters.filterIsInstance<TextFilter>().forEach { filter ->
            if (filter.state.isNotEmpty()) {
                val splitted = filter.state.split(",").filter(String::isNotBlank)
                if (splitted.size < 2 && filter.type != "tags") {
                    modifiedQuery += " ${filter.type}:\"${filter.state.replace(" ", "+")}\""
                } else {
                    splitted.forEach { tag ->
                        val trimmed = tag.trim().lowercase()
                        modifiedQuery += if (trimmed.startsWith('-')) {
                            " -${filter.type}:\"${trimmed.removePrefix("-").replace(" ", "+")}\""
                        } else {
                            " ${filter.type}:\"${trimmed.replace(" ", "+")}\""
                        }
                    }
                }
            }
        }
        uri.appendQueryParameter("f_search", modifiedQuery)

        activeFilters.filterIsInstance<GenreGroup>().firstOrNull()?.state?.let {
            val check = it.any { option -> option.state }
            if (!check) {
                for (i in it) {
                    i.state = true
                }
            }
        }

        activeFilters.forEach {
            if (it is UriFilter) it.addToUri(uri)
        }

        if (uri.toString().contains("f_spf") || uri.toString().contains("f_spt")) {
            if (page > 1) uri.appendQueryParameter("from", lastMangaId)
        }

        return parseListing(client.call(exGet(uri.toString(), page)).asJsoup())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val currentHost = baseUrl.toHttpUrl().host
        if (url.host != currentHost && url.host != "e-hentai.org" && url.host != "exhentai.org") return null
        val segments = url.pathSegments
        if (segments.firstOrNull() != "g") return null
        val id = segments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        val token = segments.getOrNull(2)?.takeIf { it.isNotBlank() }
        val requestUrl = if (token != null) "$baseUrl/g/$id/$token" else "$baseUrl/g/$id"
        val response = client.call(exGet(requestUrl))
        val detailUrl = if (token != null) "/g/$id/$token/" else "/g/$id/"
        return parseDetails(response.asJsoup(), detailUrl)
    }

    private fun languageTag(enforceLanguageFilter: Boolean = false): String = if (enforceLanguageFilter || getEnforceLanguagePref()) "language:$ehLang" else ""

    private fun exGet(url: String, page: Int? = null, additionalHeaders: Headers? = null, cache: Boolean = true): Request {
        val pageIndex = if (page == 1) null else page
        val target = pageIndex?.let { addParam(url, "next", lastMangaId) } ?: url
        val mergedHeaders = additionalHeaders?.let { header ->
            val headersBuilder = headers.newBuilder()
            header.toMultimap().forEach { (t, u) ->
                u.forEach {
                    headersBuilder.add(t, it)
                }
            }
            headersBuilder.build()
        } ?: headers

        val builder = Request.Builder().url(target).headers(mergedHeaders)
        if (!cache) {
            builder.cacheControl(CacheControl.FORCE_NETWORK)
        }
        return builder.build()
    }

    @SuppressLint("DefaultLocale")
    private fun parseDetails(document: Document, mangaUrl: String): SManga {
        val metadata = ExGalleryMetadata()
        with(metadata) {
            url = mangaUrl
            title = document.select("#gn").text().nullIfBlank()?.trim()
            altTitle = document.select("#gj").text().nullIfBlank()?.trim()

            thumbnailUrl = document.select("#gd1 div").attr("style").nullIfBlank()?.let {
                it.substring(it.indexOf('(') + 1 until it.lastIndexOf(')'))
            }
            genre = document.select("#gdc div").text().nullIfBlank()?.trim()?.lowercase()
            uploader = document.select("#gdn").text().nullIfBlank()?.trim()

            document.select("#gdd tr").forEach {
                it.select(".gdt1")
                    .text()
                    .nullIfBlank()
                    ?.trim()
                    ?.let { left ->
                        it.select(".gdt2")
                            .text()
                            .nullIfBlank()
                            ?.trim()
                            ?.let { right ->
                                ignore {
                                    when (
                                        left.removeSuffix(":")
                                            .lowercase()
                                    ) {
                                        "posted" -> datePosted = EX_DATE_FORMAT.parse(right)?.time ?: 0
                                        "visible" -> visible = right.nullIfBlank()
                                        "language" -> {
                                            language = right.removeSuffix(TR_SUFFIX).trim().nullIfBlank()
                                            translated = right.endsWith(TR_SUFFIX, true)
                                        }
                                        "file size" -> size = parseHumanReadableByteCount(right)?.toLong()
                                        "length" -> length = right.removeSuffix("pages").trim().nullIfBlank()?.toInt()
                                        "favorited" -> favorites = right.removeSuffix("times").trim().nullIfBlank()?.toInt()
                                    }
                                }
                            }
                    }
            }

            ignore {
                averageRating = document.select("#rating_label")
                    .text()
                    .removePrefix("Average:")
                    .trim()
                    .nullIfBlank()
                    ?.toDouble()
                ratingCount = document.select("#rating_count")
                    .text()
                    .trim()
                    .nullIfBlank()
                    ?.toInt()
            }

            tags.clear()
            document.select("#taglist tr").forEach {
                val namespace = it.select(".tc").text().removeSuffix(":")
                val currentTags = it.select("div").map { element ->
                    Tag(
                        element.text().trim(),
                        element.hasClass("gtl"),
                    )
                }
                tags[namespace] = currentTags
            }
        }

        val manga = SManga(url = mangaUrl, title = metadata.title.orEmpty())
        metadata.copyTo(manga)
        manga.updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
        return manga
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val chapter = SChapter(
            url = manga.url,
            name = "Chapter",
            number = 1.0,
        )
        if (!fetchDetails) {
            return SMangaUpdate(manga, listOf(chapter))
        }
        val response = client.call(exGet("$baseUrl${manga.url}"))
        val details = parseDetails(response.asJsoup(), response.request.url.encodedPath)
        return SMangaUpdate(details, listOf(chapter))
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val urls = mutableListOf<String>()
        var nextUrl: String? = "$baseUrl/${chapter.url}"
        while (nextUrl != null) {
            val document = client.call(exGet(nextUrl, null, headers)).asJsoup()
            urls += document.select("#gdt a").map {
                it.attr("href")
            }
            nextUrl = document.select("a[onclick=return false]").last()?.let {
                if (it.text() == ">") it.attr("href") else null
            }
        }
        return urls.mapIndexed { i, s ->
            Page(i, url = s)
        }
    }

    override suspend fun getImageUrl(page: Page): String = client.call(exGet(page.url)).asJsoup().select("#img").attr("abs:src")

    private fun addParam(url: String, param: String, value: String) = Uri.parse(url)
        .buildUpon()
        .appendQueryParameter(param, value)
        .toString()

    private val cookiesHeader by lazy {
        val cookies = mutableMapOf<String, String>()

        val settings = mutableListOf<String>()
        settings += "prn_n"
        settings += "xl_" + languageMappings.filter { it.first != ehLang }
            .flatMap { it.second }
            .joinToString("x")

        cookies["uconfig"] = buildSettings(settings)
        cookies["nw"] = "1"
        cookies["ipb_member_id"] = memberId
        cookies["ipb_pass_hash"] = passHash
        cookies["igneous"] = igneous

        buildCookies(cookies)
    }

    private fun buildSettings(settings: List<String?>) = settings.filterNotNull().joinToString(separator = "-")

    private fun buildCookies(cookies: Map<String, String>) = cookies.entries.joinToString(separator = "; ", postfix = ";") {
        "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
    }

    override fun getFilterList(data: JsonElement?): FilterList = buildFilterList()

    private fun buildFilterList() = FilterList(
        EnforceLanguageFilter(getEnforceLanguagePref()),
        Favorites(),
        Watched(),
        GenreGroup(),
        Filter.Header("Separate tags with commas (,)"),
        Filter.Header("Prepend with dash (-) to exclude"),
        Filter.Header("Use 'Female Tags' or 'Male Tags' for specific categories. 'Tags' searches all categories."),
        TextFilter("Tags", "tag"),
        TextFilter("Female Tags", "female"),
        TextFilter("Male Tags", "male"),
        AdvancedGroup(),
    )

    internal open class TextFilter(name: String, val type: String, val specific: String = "") : Filter.Text(name)

    class Watched :
        CheckBox("Watched List"),
        UriFilter {
        override fun addToUri(builder: Uri.Builder) {
            if (state) {
                builder.appendPath("watched")
            }
        }
    }

    class Favorites :
        CheckBox("Favorites"),
        UriFilter {
        override fun addToUri(builder: Uri.Builder) {
            if (state) {
                builder.appendPath("favorites.php")
            }
        }
    }

    class GenreOption(name: String, private val genreId: String) :
        CheckBox(name, false),
        UriFilter {
        override fun addToUri(builder: Uri.Builder) {
            builder.appendQueryParameter("f_$genreId", if (state) "1" else "0")
        }
    }

    class GenreGroup :
        UriGroup<GenreOption>(
            "Genres",
            listOf(
                GenreOption("Dōjinshi", "doujinshi"),
                GenreOption("Manga", "manga"),
                GenreOption("Artist CG", "artistcg"),
                GenreOption("Game CG", "gamecg"),
                GenreOption("Western", "western"),
                GenreOption("Non-H", "non-h"),
                GenreOption("Image Set", "imageset"),
                GenreOption("Cosplay", "cosplay"),
                GenreOption("Asian Porn", "asianporn"),
                GenreOption("Misc", "misc"),
            ),
        )

    class AdvancedOption(name: String, private val param: String, defValue: Boolean = false) :
        CheckBox(name, defValue),
        UriFilter {
        override fun addToUri(builder: Uri.Builder) {
            if (state) {
                builder.appendQueryParameter(param, "on")
            }
        }
    }

    open class PageOption(name: String, private val queryKey: String) :
        Text(name),
        UriFilter {
        override fun addToUri(builder: Uri.Builder) {
            if (state.isNotBlank()) {
                if (builder.build().getQueryParameters("f_sp").isEmpty()) {
                    builder.appendQueryParameter("f_sp", "on")
                }

                builder.appendQueryParameter(queryKey, state.trim())
            }
        }
    }

    class MinPagesOption : PageOption("Minimum Pages", "f_spf")
    class MaxPagesOption : PageOption("Maximum Pages", "f_spt")

    class RatingOption :
        Select<String>(
            "Minimum Rating",
            arrayOf(
                "Any",
                "2 stars",
                "3 stars",
                "4 stars",
                "5 stars",
            ),
        ),
        UriFilter {
        override fun addToUri(builder: Uri.Builder) {
            if (state > 0) {
                builder.appendQueryParameter("f_srdd", (state + 1).toString())
                builder.appendQueryParameter("f_sr", "on")
            }
        }
    }

    class AdvancedGroup :
        UriGroup<Filter<*>>(
            "Advanced Options",
            listOf(
                AdvancedOption("Search Gallery Name", "f_sname", true),
                AdvancedOption("Search Gallery Tags", "f_stags", true),
                AdvancedOption("Search Gallery Description", "f_sdesc"),
                AdvancedOption("Search Torrent Filenames", "f_storr"),
                AdvancedOption("Only Show Galleries With Torrents", "f_sto"),
                AdvancedOption("Search Low-Power Tags", "f_sdt1"),
                AdvancedOption("Search Downvoted Tags", "f_sdt2"),
                AdvancedOption("Show Expunged Galleries", "f_sh"),
                RatingOption(),
                MinPagesOption(),
                MaxPagesOption(),
            ),
        )

    private class EnforceLanguageFilter(default: Boolean) : CheckBox("Enforce language", default)

    private val languageMappings = listOf(
        Pair("japanese", listOf("0", "1024", "2048")),
        Pair("english", listOf("1", "1025", "2049")),
        Pair("chinese", listOf("10", "1034", "2058")),
        Pair("dutch", listOf("20", "1044", "2068")),
        Pair("french", listOf("30", "1054", "2078")),
        Pair("german", listOf("40", "1064", "2088")),
        Pair("hungarian", listOf("50", "1074", "2098")),
        Pair("italian", listOf("60", "1084", "2108")),
        Pair("korean", listOf("70", "1094", "2118")),
        Pair("polish", listOf("80", "1104", "2128")),
        Pair("portuguese", listOf("90", "1114", "2138")),
        Pair("russian", listOf("100", "1124", "2148")),
        Pair("spanish", listOf("110", "1134", "2158")),
        Pair("thai", listOf("120", "1144", "2168")),
        Pair("vietnamese", listOf("130", "1154", "2178")),
        Pair("n/a", listOf("254", "1278", "2302")),
        Pair("other", listOf("255", "1279", "2303")),
    )

    companion object {
        const val QUERY_PREFIX = "?f_apply=Apply+Filter"
        const val PREFIX_ID_SEARCH = "id:"
        const val TR_SUFFIX = "TR"

        private val EH_LANG_BY_LANG = mapOf(
            "ja" to "japanese",
            "en" to "english",
            "zh" to "chinese",
            "nl" to "dutch",
            "fr" to "french",
            "de" to "german",
            "hu" to "hungarian",
            "it" to "italian",
            "ko" to "korean",
            "pl" to "polish",
            "pt-BR" to "portuguese",
            "ru" to "russian",
            "es" to "spanish",
            "th" to "thai",
            "vi" to "vietnamese",
            "none" to "n/a",
            "other" to "other",
        )

        private const val ENFORCE_LANGUAGE_PREF_KEY = "ENFORCE_LANGUAGE"
        private const val ENFORCE_LANGUAGE_PREF_TITLE = "Enforce Language"
        private const val ENFORCE_LANGUAGE_PREF_SUMMARY = "If checked, forces browsing of manga matching a language tag"
        private const val ENFORCE_LANGUAGE_PREF_DEFAULT_VALUE = false

        private const val MEMBER_ID_PREF_KEY = "MEMBER_ID"
        private const val MEMBER_ID_PREF_TITLE = "ipb_member_id"
        private const val MEMBER_ID_PREF_SUMMARY = "ipb_member_id value"
        private const val MEMBER_ID_PREF_DEFAULT_VALUE = ""

        private const val PASS_HASH_PREF_KEY = "PASS_HASH"
        private const val PASS_HASH_PREF_TITLE = "ipb_pass_hash"
        private const val PASS_HASH_PREF_SUMMARY = "ipb_pass_hash value"
        private const val PASS_HASH_PREF_DEFAULT_VALUE = ""

        private const val IGNEOUS_PREF_KEY = "IGNEOUS"
        private const val IGNEOUS_PREF_TITLE = "igneous"
        private const val IGNEOUS_PREF_SUMMARY = "igneous value override"
        private const val IGNEOUS_PREF_DEFAULT_VALUE = ""

        private const val FORCE_EH = "FORCE_EH"
        private const val FORCE_EH_TITLE = "Force e-hentai"
        private const val FORCE_EH_SUMMARY = "Force e-hentai to avoid content on exhentai"
        private const val FORCE_EH_DEFAULT_VALUE = true
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val forceEhPref = CheckBoxPreference(screen.context).apply {
            key = FORCE_EH
            title = FORCE_EH_TITLE
            summary = FORCE_EH_SUMMARY
            setDefaultValue(FORCE_EH_DEFAULT_VALUE)
        }

        val enforceLanguagePref = CheckBoxPreference(screen.context).apply {
            key = "${ENFORCE_LANGUAGE_PREF_KEY}_$lang"
            title = ENFORCE_LANGUAGE_PREF_TITLE
            summary = ENFORCE_LANGUAGE_PREF_SUMMARY
            setDefaultValue(ENFORCE_LANGUAGE_PREF_DEFAULT_VALUE)
        }

        val memberIdPref = EditTextPreference(screen.context).apply {
            key = MEMBER_ID_PREF_KEY
            title = MEMBER_ID_PREF_TITLE
            summary = MEMBER_ID_PREF_SUMMARY

            setDefaultValue(MEMBER_ID_PREF_DEFAULT_VALUE)
        }

        val passHashPref = EditTextPreference(screen.context).apply {
            key = PASS_HASH_PREF_KEY
            title = PASS_HASH_PREF_TITLE
            summary = PASS_HASH_PREF_SUMMARY

            setDefaultValue(PASS_HASH_PREF_DEFAULT_VALUE)
        }

        val igneousPref = EditTextPreference(screen.context).apply {
            key = IGNEOUS_PREF_KEY
            title = IGNEOUS_PREF_TITLE
            summary = IGNEOUS_PREF_SUMMARY

            setDefaultValue(IGNEOUS_PREF_DEFAULT_VALUE)
        }

        screen.addPreference(forceEhPref)
        screen.addPreference(memberIdPref)
        screen.addPreference(passHashPref)
        screen.addPreference(igneousPref)
        screen.addPreference(enforceLanguagePref)
    }

    private fun getEnforceLanguagePref(): Boolean = preferences.getBoolean("${ENFORCE_LANGUAGE_PREF_KEY}_$lang", ENFORCE_LANGUAGE_PREF_DEFAULT_VALUE)

    private fun getCookieValue(cookieTitle: String, defaultValue: String, prefKey: String): String {
        val cookies = webViewCookieManager.getCookie("https://forums.e-hentai.org")
        var value: String? = null

        if (cookies != null) {
            val cookieArray = cookies.split("; ")
            for (cookie in cookieArray) {
                if (cookie.startsWith("$cookieTitle=")) {
                    value = cookie.split("=")[1]

                    break
                }
            }
        }

        if (value == null) {
            value = preferences.getString(prefKey, defaultValue) ?: defaultValue
        }

        return value
    }

    private fun getPassHashPref(): String = getCookieValue(PASS_HASH_PREF_TITLE, PASS_HASH_PREF_DEFAULT_VALUE, PASS_HASH_PREF_KEY)

    private fun getMemberIdPref(): String = getCookieValue(MEMBER_ID_PREF_TITLE, MEMBER_ID_PREF_DEFAULT_VALUE, MEMBER_ID_PREF_KEY)

    private fun getIgneousPref(): String = getCookieValue(IGNEOUS_PREF_TITLE, IGNEOUS_PREF_DEFAULT_VALUE, IGNEOUS_PREF_KEY)

    private fun getForceEhPref(): Boolean = preferences.getBoolean(FORCE_EH, FORCE_EH_DEFAULT_VALUE)
}
