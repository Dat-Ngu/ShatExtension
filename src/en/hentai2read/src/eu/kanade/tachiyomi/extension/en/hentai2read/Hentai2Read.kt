package eu.kanade.tachiyomi.extension.en.hentai2read

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Hentai2Read source for the redesigned site.
 *
 * Listings, search results, manga details, chapter lists and reader pages are server-rendered
 * with an Inertia `data-page="app"` JSON payload; the source parses that payload instead of the
 * old styling-dependent HTML selectors.
 */
@Source
abstract class Hentai2Read : KeiSource() {

    override val supportsLatest = true

    private fun Document.inertiaProps(): PageProps {
        val raw = selectFirst("script[data-page=\"app\"]")?.data()
            ?: throw Exception(
                "Hentai2Read page data not found - the site format may have changed. Page title: \"${title()}\"",
            )
        return raw.parseAs<InertiaPage>().props
    }

    private fun BookCard.toSManga(): SManga? {
        if (type.equals("video", ignoreCase = true) || url.startsWith("/video/")) return null
        if (url.isBlank() || title.isBlank()) return null
        return SManga(
            url = url,
            title = title,
            thumbnailUrl = cover,
        )
    }

    private fun parseBookList(props: PageProps): MangasPage {
        val books = props.books ?: return MangasPage(emptyList(), false)
        return MangasPage(
            mangas = books.data.mapNotNull { it.toSManga() },
            hasNextPage = books.page < books.lastPage,
        )
    }

    private suspend fun fetchBrowse(path: String): MangasPage {
        val document = client.get("$baseUrl$path", Fetch.DOCUMENT).asJsoup()
        return parseBookList(document.inertiaProps())
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val path = if (page <= 1) "/browse/most-viewed" else "/browse/most-viewed/page-$page"
        return fetchBrowse(path)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val path = if (page <= 1) "/browse" else "/browse/page-$page"
        return fetchBrowse(path)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        var searchQuery = query.trim()
        if (searchQuery.startsWith(PREFIX_ID_SEARCH)) {
            val target = searchQuery.removePrefix(PREFIX_ID_SEARCH).trim()
            if (target.startsWith("/")) {
                val props = fetchPageProps(target)
                val book = props.book ?: throw missingBookError(target)
                return MangasPage(listOf(book.toSManga(book.url.ifBlank { target })), false)
            }
            val resolved = resolveLegacyMangaPath(target)
            if (resolved != null) {
                val props = fetchPageProps(resolved)
                val book = props.book
                if (book != null) {
                    return MangasPage(listOf(book.toSManga(book.url.ifBlank { resolved })), false)
                }
            }
            searchQuery = target
        }
        return parseBookList(fetchSearchProps(page, searchQuery, filters))
    }

    private suspend fun fetchSearchProps(page: Int, query: String, filters: FilterList): PageProps {
        val document = client.get(buildSearchUrl(page, query, filters), Fetch.DOCUMENT).asJsoup()
        return document.inertiaProps()
    }

    private fun buildSearchUrl(page: Int, query: String, filters: FilterList): HttpUrl {
        val activeFilters = if (filters.isEmpty()) buildFilterList() else filters
        val sort = activeFilters.filterIsInstance<SortFilter>().firstOrNull()?.getValue().orEmpty()
        val type = activeFilters.filterIsInstance<TypeFilter>().firstOrNull()?.getValue().orEmpty()
        val status = activeFilters.filterIsInstance<StatusFilter>().firstOrNull()?.getValue().orEmpty()

        val terms = mutableListOf<String>()
        if (query.isNotBlank()) terms.add(query)
        activeFilters.filterIsInstance<ArtistFilter>().firstOrNull()?.state.orEmpty()
            .split(",")
            .map(String::trim)
            .filter(String::isNotBlank)
            .forEach { name ->
                val cleaned = name.removePrefix("-").trim().replace("\"", "")
                if (cleaned.isNotEmpty()) terms.add("artist:\"$cleaned\"")
            }
        activeFilters.filterIsInstance<TagsFilter>().firstOrNull()?.state.orEmpty()
            .split(",")
            .map(String::trim)
            .filter(String::isNotBlank)
            .forEach { raw ->
                val exclude = raw.startsWith("-")
                val cleaned = raw.removePrefix("-").trim().removeSurrounding("\"").replace("\"", "")
                if (cleaned.isNotEmpty()) {
                    terms.add((if (exclude) "-" else "") + "tag:\"$cleaned\"")
                }
            }

        val builder = "$baseUrl/search".toHttpUrl().newBuilder()
        val combinedQuery = terms.joinToString(" ").trim()
        if (combinedQuery.isNotEmpty()) builder.addQueryParameter("q", combinedQuery)
        if (type.isNotEmpty()) builder.addQueryParameter("type", type)
        if (sort.isNotEmpty()) builder.addQueryParameter("sort", sort)
        if (status.isNotEmpty()) builder.addQueryParameter("status", status)
        if (page > 1) builder.addQueryParameter("page", page.toString())
        return builder.build()
    }

    private fun normalizePath(raw: String): String {
        val trimmed = raw.trim()
        val path = if (trimmed.startsWith("http", ignoreCase = true)) {
            trimmed.toHttpUrlOrNull()?.encodedPath ?: trimmed
        } else {
            trimmed
        }
        return "/" + path.trim('/')
    }

    private suspend fun fetchPageProps(path: String): PageProps {
        val normalized = normalizePath(path)
        val document = client.get("$baseUrl$normalized", Fetch.DOCUMENT).asJsoup()
        return document.inertiaProps()
    }

    private fun missingBookError(path: String): Nothing = throw Exception("Hentai2Read manga page not found for $path - the site format may have changed.")

    private suspend fun resolveMangaPath(rawUrl: String): String? {
        val path = normalizePath(rawUrl)
        if (BOOK_PATH_PREFIXES.any { path.startsWith(it) }) return path
        if (path.startsWith("/reader/")) {
            return fetchPageProps(path).book?.url?.takeIf { it.isNotBlank() }
        }
        if (path.startsWith("/video/")) return null
        val slug = path.trim('/').substringAfterLast('/').substringBefore("?").substringBefore("#")
        if (slug.isBlank() || slug in NON_MANGA_SEGMENTS) return null
        return resolveLegacyMangaPath(slug)
    }

    private suspend fun resolveLegacyMangaPath(slug: String): String? {
        if (slug.isBlank()) return null
        val normalizedSlug = slug.replace('_', '-')
        val props = fetchSearchProps(1, slug.replace('-', ' ').replace('_', ' '), FilterList())
        val cards = props.books?.data.orEmpty().filterNot { it.type.equals("video", ignoreCase = true) }
        return cards.firstOrNull { card ->
            val cardSlug = card.url.trim('/').substringAfter('-', "")
            cardSlug.equals(slug, ignoreCase = true) ||
                cardSlug.equals(normalizedSlug, ignoreCase = true) ||
                card.url.trimEnd('/').endsWith("/$normalizedSlug", ignoreCase = true)
        }?.url
    }

    private suspend fun fetchMangaDetails(path: String): SManga {
        val props = fetchPageProps(path)
        val book = props.book ?: throw missingBookError(path)
        return book.toSManga(book.url.ifBlank { path })
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val path = normalizePath(url.encodedPath)
        if (path == "/") return null
        if (path.startsWith("/reader/")) {
            val bookPath = fetchPageProps(path).book?.url?.takeIf { it.isNotBlank() } ?: return null
            return fetchMangaDetails(bookPath)
        }
        if (path.startsWith("/video/")) return null
        if (BOOK_PATH_PREFIXES.none { path.startsWith(it) }) {
            val slug = path.trim('/').substringAfterLast('/')
            if (slug.isBlank() || slug in NON_MANGA_SEGMENTS) return null
            val resolved = resolveLegacyMangaPath(slug) ?: return null
            return fetchMangaDetails(resolved)
        }
        return fetchMangaDetails(path)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val resolved = resolveMangaPath(manga.url) ?: throw missingBookError(manga.url)
        val props = fetchPageProps(resolved)
        val book = props.book ?: throw missingBookError(resolved)
        return SMangaUpdate(
            manga = book.toSManga(book.url.ifBlank { resolved }),
            chapters = props.chapters.mapNotNull { it.toSChapter() },
        )
    }

    private fun Book.toSManga(mangaUrl: String): SManga {
        val artistNames = groupNames("artist")
        val authorNames = groupNames("author").ifEmpty { groupNames("circle") }.ifEmpty { artistNames }
        val parodyNames = groupNames("parody")
        val characterNames = groupNames("character")
        val languageNames = groupNames("language")
        val genreList = tags.map { it.name }.filter { it.isNotBlank() }.distinct()

        val descriptionParts = mutableListOf<String>()
        description?.takeIf { it.isNotBlank() }?.let { descriptionParts.add(it) }
        alt?.takeIf { it.isNotBlank() }?.let { descriptionParts.add("Alternative Title:\n$it") }
        if (parodyNames.isNotEmpty()) descriptionParts.add("Parody:\n${parodyNames.joinToString()}")
        if (characterNames.isNotEmpty()) descriptionParts.add("Character:\n${characterNames.joinToString()}")
        if (languageNames.isNotEmpty()) descriptionParts.add("Language:\n${languageNames.joinToString()}")
        if (pageCount > 0) descriptionParts.add("Pages: $pageCount")

        return SManga(
            url = mangaUrl.ifBlank { url },
            title = title,
            thumbnailUrl = cover,
            author = authorNames.joinToString(", ").ifBlank { null },
            artist = artistNames.joinToString(", ").ifBlank { null },
            genres = genreList,
            description = descriptionParts.joinToString("\n\n").ifBlank { null },
            status = when {
                status?.label?.contains("Ongoing", ignoreCase = true) == true -> SManga.Status.ONGOING
                status?.label?.contains("Completed", ignoreCase = true) == true -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
        )
    }

    private fun Book.groupNames(type: String): List<String> = groups
        .filter { it.type.equals(type, ignoreCase = true) || it.label.equals(type, ignoreCase = true) }
        .flatMap { it.tags }
        .map { it.name }
        .filter { it.isNotBlank() }

    private fun Chapter.toSChapter(): SChapter? {
        if (url.isBlank()) return null
        val name = label?.takeIf { it.isNotBlank() }
            ?: title?.takeIf { it.isNotBlank() }
            ?: "Chapter"
        return SChapter(
            url = url,
            name = name,
            number = number?.toDoubleOrNull() ?: Double.NaN,
            dateUpload = date?.takeIf { it.isNotBlank() }?.let {
                CHAPTER_DATE_FORMAT.tryParseDate(it, ZoneOffset.UTC)
            } ?: 0L,
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val props = fetchPageProps(chapter.url)
        val imageUrls = props.images.filter { it.isNotBlank() }
            .ifEmpty { props.avif.filterNotNull().filter { it.isNotBlank() } }
        if (imageUrls.isEmpty()) {
            throw Exception("Hentai2Read page images not found for ${chapter.url} - the site format may have changed.")
        }
        return imageUrls.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = buildFilterList()

    private fun buildFilterList() = FilterList(
        SortFilter(),
        TypeFilter(),
        StatusFilter(),
        Filter.Separator(),
        Filter.Header("Separate values with commas (,)"),
        Filter.Header("Prepend a tag with dash (-) to exclude"),
        ArtistFilter(),
        TagsFilter(),
    )

    private class SortFilter :
        Filter.Select<String>(
            "Sort by",
            arrayOf(
                "Best match",
                "Newest",
                "Oldest",
                "Recently updated",
                "Most read",
                "Highest rated",
                "A to Z",
                "Most chapters",
                "Most pages",
                "Fewest pages",
            ),
        ) {
        fun getValue(): String = SORT_VALUES[state]
    }

    private class TypeFilter :
        Filter.Select<String>(
            "Type",
            arrayOf("Any", "Original", "Doujinshi", "Image sets"),
        ) {
        fun getValue(): String = TYPE_VALUES[state]
    }

    private class StatusFilter :
        Filter.Select<String>(
            "Status",
            arrayOf("Any", "Ongoing", "Completed"),
        ) {
        fun getValue(): String = STATUS_VALUES[state]
    }

    private class ArtistFilter : Filter.Text("Artist")

    private class TagsFilter : Filter.Text("Tags")

    companion object {
        const val PREFIX_ID_SEARCH = "id:"

        private val SORT_VALUES = arrayOf(
            "",
            "newest",
            "oldest",
            "latest",
            "most-viewed",
            "top-rated",
            "alphabetical",
            "most-chapters",
            "most-pages",
            "fewest-pages",
        )
        private val TYPE_VALUES = arrayOf("", "original", "doujinshi", "imageset")
        private val STATUS_VALUES = arrayOf("", "ongoing", "completed")
        private val BOOK_PATH_PREFIXES = listOf("/doujinshi/", "/original/", "/imageset/")
        private val NON_MANGA_SEGMENTS = setOf(
            "browse",
            "search",
            "login",
            "register",
            "user",
            "news",
            "community",
            "faq",
            "dmca",
            "2257",
            "announcements",
            "app",
            "download",
            "books",
        )
        private val CHAPTER_DATE_FORMAT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
    }
}

@Serializable
private class InertiaPage(
    val props: PageProps = PageProps(),
)

@Serializable
private class PageProps(
    val book: Book? = null,
    val chapters: List<Chapter> = emptyList(),
    val books: Books? = null,
    val images: List<String> = emptyList(),
    val avif: List<String?> = emptyList(),
)

@Serializable
private class Books(
    val data: List<BookCard> = emptyList(),
    val page: Int = 1,
    val lastPage: Int = 1,
)

@Serializable
private class BookCard(
    val id: Long = 0,
    val title: String = "",
    val url: String = "",
    val cover: String? = null,
    val type: String? = null,
)

@Serializable
private class Book(
    val id: Long = 0,
    val title: String = "",
    val url: String = "",
    val cover: String? = null,
    val alt: String? = null,
    val status: LabeledUrl? = null,
    val type: LabeledUrl? = null,
    val year: Int? = null,
    val pageCount: Int = 0,
    val description: String? = null,
    val tags: List<TagInfo> = emptyList(),
    val groups: List<TagGroup> = emptyList(),
)

@Serializable
private class LabeledUrl(
    val label: String? = null,
    val url: String? = null,
)

@Serializable
private class TagGroup(
    val label: String = "",
    val type: String? = null,
    val tags: List<TagInfo> = emptyList(),
)

@Serializable
private class TagInfo(
    val id: Long = 0,
    val name: String = "",
    val type: String? = null,
    val url: String? = null,
)

@Serializable
private class Chapter(
    val id: Long = 0,
    val number: String? = null,
    val title: String? = null,
    val label: String? = null,
    val url: String = "",
    val date: String? = null,
)
