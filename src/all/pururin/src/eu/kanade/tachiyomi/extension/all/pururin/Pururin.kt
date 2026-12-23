package eu.kanade.tachiyomi.extension.all.pururin

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class Pururin : KeiSource() {

    private val searchLang: Pair<String, String>? = when (lang) {
        "en" -> Pair("13010", "english")
        "ja" -> Pair("13011", "japanese")
        else -> null
    }

    private val langPath: String = when (lang) {
        "en" -> "/tags/language/13010/english"
        "ja" -> "/tags/language/13011/japanese"
        else -> ""
    }

    override val supportsLatest = true

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaList(client.get("$baseUrl/browse$langPath?sort=most-popular&page=$page", Fetch.DOCUMENT).asJsoup())

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaList(client.get("$baseUrl/browse$langPath?page=$page", Fetch.DOCUMENT).asJsoup())

    private fun parseMangaList(document: Document): MangasPage = MangasPage(
        mangas = document.select("a.card").map { it.toSManga() },
        hasNextPage = document.selectFirst(".page-item [rel=next]") != null,
    )

    private fun Element.toSManga(): SManga = SManga(
        url = getUrlWithoutDomain(attr("abs:href")),
        title = attr("title"),
        thumbnailUrl = select("img").attr("abs:src"),
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val includeTags = mutableListOf<Pair<String, String>>()
        val excludeTags = mutableListOf<Pair<String, String>>()
        var pagesMin = 1
        var pagesMax = 9999
        var sortBy = "newest"

        if (searchLang != null) includeTags.add(searchLang)

        filters.forEach {
            when (it) {
                is SelectFilter -> sortBy = it.getValue()

                is TypeFilter -> {
                    val (_, inactiveFilters) = it.state.partition { stIt -> stIt.state }
                    excludeTags += inactiveFilters.map { fil -> Pair(fil.value, "${fil.name} [Category]") }
                }

                is PageFilter -> {
                    if (it.state.isNotEmpty()) {
                        val (min, max) = parsePageRange(it.state)
                        pagesMin = min
                        pagesMax = max
                    }
                }

                is TextFilter -> {
                    if (it.state.isNotEmpty()) {
                        it.state.split(",").filter(String::isNotBlank).map { tag ->
                            val trimmed = tag.trim()
                            if (trimmed.startsWith('-')) {
                                tagSearch(trimmed.lowercase().removePrefix("-"), it.type)?.let { tagInfo ->
                                    excludeTags.add(tagInfo)
                                }
                            } else {
                                tagSearch(trimmed.lowercase(), it.type)?.let { tagInfo ->
                                    includeTags.add(tagInfo)
                                }
                            }
                        }
                    }
                }
                else -> {}
            }
        }

        if (query.isEmpty()) {
            when {
                excludeTags.size == 1 && includeTags.isEmpty() -> excludeTags.addAll(excludeTags)
                includeTags.size == 1 && excludeTags.isEmpty() -> {
                    val url = baseUrl.toHttpUrl().newBuilder().apply {
                        addPathSegment("browse")
                        addPathSegment("tags")
                        addPathSegment("content")
                        addPathSegment(includeTags[0].first)
                        addQueryParameter("sort", sortBy)
                        addQueryParameter("start_page", pagesMin.toString())
                        addQueryParameter("last_page", pagesMax.toString())
                        if (page > 1) addQueryParameter("page", page.toString())
                    }.build()
                    return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
                }
            }
        }

        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("search")
            addQueryParameter("q", query)
            addQueryParameter("sort", sortBy)
            addQueryParameter("start_page", pagesMin.toString())
            addQueryParameter("last_page", pagesMax.toString())
            if (includeTags.isNotEmpty()) addQueryParameter("included_tags", includeTags.toValue())
            if (excludeTags.isNotEmpty()) addQueryParameter("excluded_tags", excludeTags.toValue())
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()

        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun List<Pair<String, String>>.toValue(): String = "[${this.joinToString(",") { "{\"id\":${it.first},\"name\":\"${it.second}\"}" }}]"

    private fun parsePageRange(query: String, minPages: Int = 1, maxPages: Int = 9999): Pair<Int, Int> {
        val num = query.filter(Char::isDigit).toIntOrNull() ?: -1
        fun limitedNum(number: Int = num): Int = number.coerceIn(minPages, maxPages)

        if (num < 0 || query.isEmpty()) return minPages to maxPages
        val second = query.getOrNull(1)
        return when (query.first()) {
            '<' -> 1 to if (second == '=') limitedNum() else limitedNum(num + 1)
            '>' -> limitedNum(if (second == '=') num else num + 1) to maxPages
            '=' -> when (second) {
                '>' -> limitedNum() to maxPages
                '<' -> 1 to limitedNum(maxPages)
                else -> limitedNum() to limitedNum()
            }
            else -> limitedNum() to limitedNum()
        }
    }

    @Serializable
    class Tag(
        val id: Int,
        val name: String,
    )

    private fun findTagByNameSubstring(tags: List<Tag>, substring: String): Pair<String, String>? {
        val tag = tags.find { it.name.contains(substring, ignoreCase = true) }
        return tag?.let { Pair(tag.id.toString(), tag.name) }
    }

    private suspend fun tagSearch(tag: String, type: String): Pair<String, String>? {
        val requestBody = FormBody.Builder()
            .add("text", tag)
            .build()
        val response = client.post("$baseUrl/api/get/tags/search", Fetch.XHR, requestBody)
        return findTagByNameSubstring(response.parseAs<List<Tag>>(), type)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get("$baseUrl${manga.url}", Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseDetails(document, manga.url),
            chapters = parseChapters(document, manga.url),
        )
    }

    private fun parseDetails(document: Document, mangaUrl: String): SManga {
        val gallery = document.select(".box-gallery")
        val genres = gallery.select("a[href*=/content/]").eachText()
        return SManga(
            url = mangaUrl,
            title = gallery.select(".title").text(),
            author = gallery.select("a[href*=/circle/]").eachText().joinToString().ifEmpty {
                gallery.select("[itemprop=author]").text()
            },
            artist = gallery.select("[itemprop=author]").eachText().joinToString(),
            genres = genres,
            description = gallery.select(".box-gallery .table-info tr")
                .filter { tr ->
                    tr.select("td").let { td ->
                        td.isNotEmpty() &&
                            td.none { it.text().contains("content", ignoreCase = true) || it.text().contains("ratings", ignoreCase = true) }
                    }
                }
                .joinToString("\n") { tr ->
                    tr.select("td").let { td ->
                        var a = td.select("a").toList()
                        if (a.isEmpty()) a = td.drop(1)
                        td.first()!!.text() + ": " + a.joinToString { it.text() }
                    }
                },
            status = SManga.Status.COMPLETED,
            thumbnailUrl = gallery.select("img").attr("abs:src"),
            initialized = true,
        )
    }

    private fun parseChapters(document: Document, mangaUrl: String): List<SChapter> {
        val chapters = document.select(".table-collection tbody tr a")
            .map { element ->
                SChapter(
                    url = getUrlWithoutDomain(element.attr("abs:href")),
                    name = element.text(),
                )
            }
            .reversed()
        if (chapters.isNotEmpty()) return chapters
        return listOf(SChapter(url = mangaUrl, name = "Chapter"))
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get("$baseUrl${chapter.url}", Fetch.DOCUMENT).asJsoup()
        return document.select(".gallery-preview a img")
            .mapIndexed { index, img ->
                val source = img.attr("abs:data-src").ifBlank { img.attr("abs:src") }
                Page(index, imageUrl = source.replace("t.", "."))
            }
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters()
}
