package eu.kanade.tachiyomi.extension.all.hitomi

import android.util.Log
import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.internal.http2.ErrorCode
import okhttp3.internal.http2.StreamResetException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.time.format.DateTimeFormatter
import java.util.LinkedHashSet
import java.util.LinkedList
import java.util.Locale
import kotlin.math.min
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalUnsignedTypes::class)
@Source
abstract class Hitomi : KeiSource() {

    private val cdnDomain = "gold-usergeneratedcontent.net"

    private val ltnUrl = "https://ltn.$cdnDomain"

    private val nozomiLang: String
        get() = NOZOMI_LANG_BY_LANG[lang] ?: lang

    override val supportsLatest = true

    private var searchKey: String? = null
    private var searchResponse: List<Int>? = null

    private var galleriesIndexVersionCache: String? = null
    private val galleriesIndexVersionMutex = Mutex()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::imageUrlInterceptor)

    override fun Headers.Builder.configureHeaders(): Headers.Builder = set("referer", "$baseUrl/")
        .set("origin", baseUrl)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val entries = getGalleryIDsFromNozomi("popular", "year", nozomiLang, page.nextPageRange()).toMangaList()
        return MangasPage(entries, entries.size >= 24)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val entries = getGalleryIDsFromNozomi(null, "index", nozomiLang, page.nextPageRange()).toMangaList()
        return MangasPage(entries, entries.size >= 24)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val key = searchStateKey(query, filters)
        var results = searchResponse
        if (page == 1 || key != searchKey || results == null) {
            results = hitomiSearch(query.trim(), filters, nozomiLang)
            searchResponse = results
            searchKey = key
        }
        val start = ((page - 1) * 25).coerceAtMost(results.size)
        val end = min(page * 25, results.size)
        val entries = results.subList(start, end).toMangaList()
        return MangasPage(entries, end < results.size)
    }

    private fun searchStateKey(query: String, filters: FilterList): String = buildString {
        append(query.trim())
        filters.forEach { filter ->
            append('|').append(filter.name).append('=')
            when (filter) {
                is TypeFilter -> append(filter.state.joinToString(",") { "${it.value}:${it.state}" })
                else -> append(filter.state)
            }
        }
    }

    private fun Int.nextPageRange(): LongRange {
        val byteOffset = ((this - 1) * 25) * 4L
        return byteOffset.until(byteOffset + 100)
    }

    private suspend fun getRangedResponse(url: String, range: LongRange?): ByteArray {
        val requestHeaders = if (range == null) {
            headers
        } else {
            headers.newBuilder()
                .set("Range", "bytes=${range.first}-${range.last}")
                .build()
        }

        val tries = 5
        repeat(tries) { attempt ->
            try {
                val response = if (range == null) {
                    client.get(url, requestHeaders, Fetch.XHR)
                } else {
                    client.get(url, requestHeaders, Fetch.XHR, CacheControl.FORCE_NETWORK)
                }
                return response.use { it.body.bytes() }
            } catch (e: StreamResetException) {
                if (e.errorCode == ErrorCode.INTERNAL_ERROR) {
                    if (attempt == tries - 1) throw e
                    Log.e(name, "Stream reset attempt ${attempt + 1}", e)
                    delay((attempt + 1).seconds)
                } else {
                    throw e
                }
            }
        }

        throw Exception("Unreachable code")
    }

    private suspend fun hitomiSearch(
        query: String,
        filters: FilterList,
        language: String = "all",
    ): List<Int> = coroutineScope {
        var sortBy: Pair<String?, String> = Pair(null, "index")
        var random = false

        val terms = query
            .trim()
            .lowercase()
            .split(Regex("\\s+"))
            .toMutableList()

        filters.forEach {
            when (it) {
                is SelectFilter -> {
                    sortBy = Pair(it.getArea(), it.getValue())
                    random = (it.vals[it.state].first == "Random")
                }

                is TypeFilter -> {
                    val (activeFilter, inactiveFilters) = it.state.partition { stIt -> stIt.state }
                    terms += when {
                        inactiveFilters.size < 5 -> inactiveFilters.map { fil -> "-type:${fil.value}" }
                        inactiveFilters.size == 5 -> listOf("type:${activeFilter[0].value}")
                        else -> listOf("type: none")
                    }
                }

                is TextFilter -> {
                    if (it.state.isNotEmpty()) {
                        terms += it.state.split(",").filter(String::isNotBlank).map { tag ->
                            val trimmed = tag.trim()
                            buildString {
                                if (trimmed.startsWith('-')) {
                                    append("-")
                                }
                                append(it.type)
                                append(":")
                                append(trimmed.lowercase().removePrefix("-"))
                            }
                        }
                    }
                }
                else -> {}
            }
        }

        if (language != "all" && sortBy == Pair(null, "index") && !terms.any { it.contains(":") }) {
            terms += "language:$language"
        }

        val positiveTerms = LinkedList<String>()
        val negativeTerms = LinkedList<String>()

        for (term in terms) {
            if (term.startsWith("-")) {
                negativeTerms.push(term.removePrefix("-"))
            } else if (term.isNotBlank()) {
                positiveTerms.push(term)
            }
        }

        val positiveResults = positiveTerms.map {
            async {
                try {
                    getGalleryIDsForQuery(it, language)
                } catch (e: HttpException) {
                    if (e.code == 404) {
                        throw Exception("Unknown query: \"$it\"")
                    } else {
                        throw e
                    }
                }
            }
        }

        val negativeResults = negativeTerms.map {
            async {
                try {
                    getGalleryIDsForQuery(it, language)
                } catch (e: HttpException) {
                    if (e.code == 404) {
                        throw Exception("Unknown query: \"$it\"")
                    } else {
                        throw e
                    }
                }
            }
        }

        val results = when {
            positiveTerms.isEmpty() || sortBy != Pair(null, "index")
            -> getGalleryIDsFromNozomi(sortBy.first, sortBy.second, language)
            else -> emptySet()
        }.toMutableSet()

        fun filterPositive(newResults: Set<Int>) {
            when {
                results.isEmpty() -> results.addAll(newResults)
                else -> results.retainAll(newResults)
            }
        }

        fun filterNegative(newResults: Set<Int>) {
            results.removeAll(newResults)
        }

        positiveResults.forEach {
            filterPositive(it.await())
        }

        negativeResults.forEach {
            filterNegative(it.await())
        }

        if (random) {
            results.toList().shuffled()
        } else {
            results.toList()
        }
    }

    private suspend fun getGalleryIDsForQuery(
        query: String,
        language: String = "all",
    ): Set<Int> {
        query.replace("_", " ").let {
            if (it.indexOf(':') > -1) {
                val sides = it.split(":")
                val ns = sides[0]
                var tag = sides[1]

                var area: String? = ns
                var lang = language
                when (ns) {
                    "female", "male" -> {
                        area = "tag"
                        tag = it
                    }

                    "language" -> {
                        area = null
                        lang = tag
                        tag = "index"
                    }
                }

                return getGalleryIDsFromNozomi(area, tag, lang)
            }

            val key = hashTerm(it)
            val node = getGalleryNodeAtAddress(0)
            val data = bSearch(key, node) ?: return emptySet()

            return getGalleryIDsFromData(data)
        }
    }

    private suspend fun getGalleryIDsFromData(data: Pair<Long, Int>): Set<Int> {
        val url = "$ltnUrl/galleriesindex/galleries.${galleriesIndexVersion()}.data"
        val (offset, length) = data
        require(length in 1..100000000) {
            "Length $length is too long"
        }

        val inbuf = getRangedResponse(url, offset.until(offset + length))

        val buffer =
            ByteBuffer
                .wrap(inbuf)
                .order(ByteOrder.BIG_ENDIAN)

        val numberOfGalleryIDs = buffer.int

        val expectedLength = numberOfGalleryIDs * 4 + 4

        require(numberOfGalleryIDs in 1..10000000) {
            "number_of_galleryids $numberOfGalleryIDs is too long"
        }
        require(inbuf.size == expectedLength) {
            "inbuf.byteLength ${inbuf.size} != expected_length $expectedLength"
        }

        val galleryIDs = LinkedHashSet<Int>(numberOfGalleryIDs, 1.0f)

        for (i in 0.until(numberOfGalleryIDs)) {
            galleryIDs.add(buffer.int)
        }

        return galleryIDs
    }

    private tailrec suspend fun bSearch(
        key: UByteArray,
        node: Node,
    ): Pair<Long, Int>? {
        fun compareArrayBuffers(
            dv1: UByteArray,
            dv2: UByteArray,
        ): Int {
            val top = min(dv1.size, dv2.size)

            for (i in 0.until(top)) {
                if (dv1[i] < dv2[i]) {
                    return -1
                } else if (dv1[i] > dv2[i]) {
                    return 1
                }
            }

            return 0
        }

        fun locateKey(
            key: UByteArray,
            node: Node,
        ): Pair<Boolean, Int> {
            for (i in node.keys.indices) {
                val cmpResult = compareArrayBuffers(key, node.keys[i])

                if (cmpResult <= 0) {
                    return Pair(cmpResult == 0, i)
                }
            }

            return Pair(false, node.keys.size)
        }

        fun isLeaf(node: Node): Boolean {
            for (subnode in node.subNodeAddresses) {
                if (subnode != 0L) {
                    return false
                }
            }

            return true
        }

        if (node.keys.isEmpty()) {
            return null
        }

        val (there, where) = locateKey(key, node)
        if (there) {
            return node.datas[where]
        } else if (isLeaf(node)) {
            return null
        }

        val nextNode = getGalleryNodeAtAddress(node.subNodeAddresses[where])
        return bSearch(key, nextNode)
    }

    private suspend fun getGalleryIDsFromNozomi(
        area: String?,
        tag: String,
        language: String,
        range: LongRange? = null,
    ): Set<Int> {
        val nozomiAddress = when (area) {
            null -> "$ltnUrl/$tag-$language.nozomi"
            else -> "$ltnUrl/$area/$tag-$language.nozomi"
        }

        val bytes = getRangedResponse(nozomiAddress, range)

        val arrayBuffer = ByteBuffer
            .wrap(bytes)
            .order(ByteOrder.BIG_ENDIAN)

        val size = arrayBuffer.remaining() / Int.SIZE_BYTES

        val nozomi = LinkedHashSet<Int>(size, 1.0f)

        while (arrayBuffer.hasRemaining()) {
            nozomi.add(arrayBuffer.int)
        }

        return nozomi
    }

    private suspend fun galleriesIndexVersion(): String {
        galleriesIndexVersionCache?.let { return it }
        return galleriesIndexVersionMutex.withLock {
            galleriesIndexVersionCache ?: client.get(
                "$ltnUrl/galleriesindex/version?_=${System.currentTimeMillis()}",
                Fetch.XHR,
            ).use { it.body.string() }.also { galleriesIndexVersionCache = it }
        }
    }

    private data class Node(
        val keys: List<UByteArray>,
        val datas: List<Pair<Long, Int>>,
        val subNodeAddresses: List<Long>,
    )

    private fun decodeNode(data: ByteArray): Node {
        val buffer = ByteBuffer
            .wrap(data)
            .order(ByteOrder.BIG_ENDIAN)

        val uData = data.toUByteArray()

        val numberOfKeys = buffer.int
        val keys = ArrayList<UByteArray>()

        for (i in 0.until(numberOfKeys)) {
            val keySize = buffer.int

            if (keySize == 0 || keySize > 32) {
                throw Exception("fatal: !keySize || keySize > 32")
            }

            keys.add(uData.sliceArray(buffer.position().until(buffer.position() + keySize)))
            buffer.position(buffer.position() + keySize)
        }

        val numberOfDatas = buffer.int
        val datas = ArrayList<Pair<Long, Int>>()

        for (i in 0.until(numberOfDatas)) {
            val offset = buffer.long
            val length = buffer.int

            datas.add(Pair(offset, length))
        }

        val numberOfSubNodeAddresses = 16 + 1
        val subNodeAddresses = ArrayList<Long>()

        for (i in 0.until(numberOfSubNodeAddresses)) {
            val subNodeAddress = buffer.long
            subNodeAddresses.add(subNodeAddress)
        }

        return Node(keys, datas, subNodeAddresses)
    }

    private suspend fun getGalleryNodeAtAddress(address: Long): Node {
        val url = "$ltnUrl/galleriesindex/galleries.${galleriesIndexVersion()}.index"

        val nodedata = getRangedResponse(url, address.until(address + 464))

        return decodeNode(nodedata)
    }

    private fun hashTerm(term: String): UByteArray = sha256(term.toByteArray()).copyOfRange(0, 4).toUByteArray()

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private suspend fun Collection<Int>.toMangaList() = coroutineScope {
        map { id ->
            async {
                try {
                    client.get("$ltnUrl/galleries/$id.js", Fetch.SCRIPT)
                        .parseScriptAs<Gallery>()
                        .toSManga()
                } catch (e: HttpException) {
                    if (e.code == 404) null else throw e
                }
            }
        }.awaitAll().filterNotNull()
    }

    private fun Gallery.toSManga() = SManga(
        url = galleryurl,
        title = title,
        author = groups?.joinToString { it.formatted } ?: artists?.joinToString { it.formatted },
        artist = artists?.joinToString { it.formatted },
        genres = tags?.map { it.formatted }.orEmpty(),
        thumbnailUrl = files.first().let {
            HttpUrl.Builder().apply {
                scheme("https")
                host(IMAGE_LOOPBACK_HOST)
                addQueryParameter(IMAGE_THUMBNAIL, "true")
                addQueryParameter(IMAGE_GIF, it.isGif.toString())
                fragment(it.hash)
            }.toString()
        },
        description = buildString {
            japaneseTitle?.let {
                append("Japanese title: ", it, "\n")
            }
            parodys?.joinToString { it.formatted }?.let {
                append("Series: ", it, "\n")
            }
            characters?.joinToString { it.formatted }?.let {
                append("Characters: ", it, "\n")
            }
            append("Type: ", type, "\n")
            append("Pages: ", files.size, "\n")
            language?.let { append("Language: ", language) }
        },
        status = SManga.Status.COMPLETED,
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
        initialized = true,
    )

    private fun Gallery.toChapter() = SChapter(
        url = galleryurl,
        name = "Chapter",
        scanlators = listOfNotNull(type),
        dateUpload = dateFormat.tryParseDateTime(date.substringBeforeLast("-")),
    )

    private fun galleryIdFromMangaUrl(url: String): String = url.substringAfterLast("-").substringBefore(".")

    private suspend fun fetchGallery(id: String): SManga = client.get("$ltnUrl/galleries/$id.js", Fetch.SCRIPT).parseScriptAs<Gallery>().toSManga()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = GALLERY_ID_REGEX.find(url.encodedPath.trimEnd('/'))?.groupValues?.get(1) ?: return null
        return try {
            fetchGallery(id)
        } catch (e: HttpException) {
            if (e.code == 404) null else throw e
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val gallery = client.get("$ltnUrl/galleries/${galleryIdFromMangaUrl(manga.url)}.js", Fetch.SCRIPT)
            .parseScriptAs<Gallery>()
        return SMangaUpdate(
            manga = gallery.toSManga(),
            chapters = listOf(gallery.toChapter()),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val id = galleryIdFromMangaUrl(chapter.url)
        val gallery = client.get("$ltnUrl/galleries/$id.js", Fetch.SCRIPT).parseScriptAs<Gallery>()
        val galleryId = galleryIdFromMangaUrl(gallery.galleryurl)

        return gallery.files.mapIndexed { idx, img ->
            val imageUrl = HttpUrl.Builder().apply {
                scheme("https")
                host(IMAGE_LOOPBACK_HOST)
                addQueryParameter(IMAGE_GIF, img.isGif.toString())
                fragment(img.hash)
            }.toString()

            Page(
                idx,
                url = "$baseUrl/reader/$galleryId.html",
                imageUrl = imageUrl,
            )
        }
    }

    override fun getImageRequest(page: Page): Request {
        val imageHeaders = headers.newBuilder()
            .set("Accept", "image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8")
            .set("Referer", page.url)
            .build()

        return Request.Builder()
            .url(page.imageUrl!!)
            .headers(imageHeaders)
            .build()
    }

    private inline fun <reified T> Response.parseScriptAs(): T = parseAs<T> { it.substringAfter("var galleryinfo = ") }

    // ------------------ gg.js ------------------
    private var scriptLastRetrieval: Long? = null
    private val mutex = Mutex()
    private var subdomainOffsetDefault = 0
    private val subdomainOffsetMap = mutableMapOf<Int, Int>()
    private var commonImageId = ""

    private suspend fun refreshScript() = mutex.withLock {
        if (scriptLastRetrieval == null || (scriptLastRetrieval!! + 60000) < System.currentTimeMillis()) {
            val ggScript = client.get(
                "$ltnUrl/gg.js?_=${System.currentTimeMillis()}",
                Fetch.SCRIPT,
            ).use { it.body.string() }

            subdomainOffsetDefault = Regex("var o = (\\d)").find(ggScript)!!.groupValues[1].toInt()
            val o = Regex("o = (\\d); break;").find(ggScript)!!.groupValues[1].toInt()

            subdomainOffsetMap.clear()
            Regex("case (\\d+):").findAll(ggScript).forEach {
                val case = it.groupValues[1].toInt()
                subdomainOffsetMap[case] = o
            }

            commonImageId = Regex("b: '(.+)'").find(ggScript)!!.groupValues[1]

            scriptLastRetrieval = System.currentTimeMillis()
        }
    }

    private suspend fun subdomainOffset(imageId: Int): Int {
        refreshScript()
        return subdomainOffsetMap[imageId] ?: subdomainOffsetDefault
    }

    private suspend fun commonImageId(): String {
        refreshScript()
        return commonImageId
    }

    private fun imageIdFromHash(hash: String): Int {
        val match = Regex("(..)(.)$").find(hash)
        return match!!.groupValues.let { it[2] + it[1] }.toInt(16)
    }

    private fun thumbPathFromHash(hash: String): String = hash.replace(Regex("""^.*(..)(.)$"""), "$2/$1")

    private fun imageUrlInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != IMAGE_LOOPBACK_HOST) {
            return chain.proceed(request)
        }

        val hash = request.url.fragment!!
        val isThumbnail = request.url.queryParameter(IMAGE_THUMBNAIL) == "true"
        val isGif = request.url.queryParameter(IMAGE_GIF) == "true"

        val type = if (isGif) {
            "webp"
        } else {
            "avif"
        }
        val imageId = imageIdFromHash(hash)
        val subDomainOffset = runBlocking { subdomainOffset(imageId) }

        val imageUrl = if (isThumbnail) {
            val subDomain = "${'a' + subDomainOffset}tn"

            "https://$subDomain.$cdnDomain/${type}bigtn/${thumbPathFromHash(hash)}/$hash.$type"
        } else {
            val commonId = runBlocking { commonImageId() }
            val subDomain = if (isGif) {
                "w${subDomainOffset + 1}"
            } else {
                "a${subDomainOffset + 1}"
            }

            "https://$subDomain.$cdnDomain/$commonId$imageId/$hash.$type"
        }

        val newRequest = request.newBuilder()
            .url(imageUrl)
            .build()

        return chain.proceed(newRequest)
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters()

    companion object {
        private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH)
        private val GALLERY_ID_REGEX = Regex("""(\d+)(?:\.html)?$""")

        private val NOZOMI_LANG_BY_LANG = mapOf(
            "all" to "all",
            "en" to "english",
            "id" to "indonesian",
            "jv" to "javanese",
            "ca" to "catalan",
            "ceb" to "cebuano",
            "cs" to "czech",
            "da" to "danish",
            "de" to "german",
            "et" to "estonian",
            "es" to "spanish",
            "eo" to "esperanto",
            "fr" to "french",
            "it" to "italian",
            "hi" to "hindi",
            "hu" to "hungarian",
            "pl" to "polish",
            "pt" to "portuguese",
            "vi" to "vietnamese",
            "tr" to "turkish",
            "ru" to "russian",
            "uk" to "ukrainian",
            "ar" to "arabic",
            "ko" to "korean",
            "zh" to "chinese",
            "ja" to "japanese",
        )
    }
}

const val IMAGE_LOOPBACK_HOST = "127.0.0.1"
const val IMAGE_THUMBNAIL = "is_thumbnail"
const val IMAGE_GIF = "is_gif"
