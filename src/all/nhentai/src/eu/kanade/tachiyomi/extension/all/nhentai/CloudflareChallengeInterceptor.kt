package eu.kanade.tachiyomi.extension.all.nhentai

import android.webkit.CookieManager
import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.runWebViewBlocking
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Solves Cloudflare challenges for nhentai in a WebView that can be shown to the user.
 *
 * Stock Mihon aborts when Cloudflare asks for an interactive Turnstile, which nhentai serves on some IPs. This
 * interceptor replaces the app's CloudflareInterceptor on this client: it detects `cf-mitigated: challenge`, clears
 * any stale `cf_clearance`, opens the request URL in a WebView with the same User-Agent, and shows the Turnstile
 * widget when the challenge does not pass by itself. The retried OkHttp request reads the new clearance from the
 * WebView's shared CookieManager. Requests to one host wait for one shared solve.
 */
internal class CloudflareChallengeInterceptor(
    private val baseUrl: String,
    private val fallbackUserAgent: () -> String,
) : Interceptor {

    private val hostLocks = ConcurrentHashMap<String, ReentrantReadWriteLock>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val lock = hostLocks.computeIfAbsent(request.url.host) { ReentrantReadWriteLock() }

        val (response, clearance) = lock.read {
            val response = chain.proceed(request)
            if (!response.isChallenge()) return response
            response to clearance(request.url)
        }

        lock.write {
            if (isCleared(request.url, clearance)) {
                response.close()
            } else {
                solve(chain.call(), request, response)
            }
        }
        val retried = chain.proceed(request)
        if (retried.isChallenge()) {
            retried.close()
            throw IOException(VERIFY_FAILED)
        }
        return retried
    }

    private fun solve(call: Call, request: Request, response: Response) {
        response.close()
        clearClearance(request.url)
        val previous = clearance(request.url)
        val url = if (request.method == "GET") request.url.toString() else "$baseUrl/"
        val userAgent = request.header("User-Agent")?.takeIf { it.isNotBlank() } ?: fallbackUserAgent()

        try {
            runWebViewBlocking<Unit>(call, timeout = SOLVE_TIMEOUT) {
                this.userAgent = userAgent
                blockImages = true
                val startedAt = TimeSource.Monotonic.markNow()
                var seenClearance: String? = null
                poll(POLL_INTERVAL) {
                    val current = clearance(request.url)
                    if (!current.isNullOrBlank() && current != previous) {
                        if (seenClearance == current) {
                            resolve(Unit)
                        } else {
                            seenClearance = current
                        }
                    } else {
                        seenClearance = null
                        if (startedAt.elapsedNow() >= SHOW_AFTER) {
                            showToUser(TURNSTILE_AREA)
                        }
                    }
                }
                loadUrl(url)
            }
        } catch (e: Exception) {
            if (call.isCanceled()) throw IOException("Canceled", e)
            throw IOException(VERIFY_FAILED, e)
        }

        if (!isCleared(request.url, previous)) {
            throw IOException(VERIFY_NOT_FINISHED)
        }
    }

    private fun Response.isChallenge(): Boolean = header("cf-mitigated").equals("challenge", ignoreCase = true)

    private fun clearance(url: HttpUrl): String? = CookieManager.getInstance()
        .getCookie(url.toString())
        ?.split(';')
        ?.map { it.trim() }
        ?.firstOrNull { it.startsWith(CLEARANCE_COOKIE) }
        ?.substringAfter('=')

    private fun isCleared(url: HttpUrl, previous: String?): Boolean {
        val current = clearance(url)
        return !current.isNullOrBlank() && current != previous
    }

    private fun clearClearance(url: HttpUrl) {
        val root = "${url.scheme}://${url.host}/"
        val manager = CookieManager.getInstance()
        manager.setCookie(root, "cf_clearance=; Max-Age=0; Path=/; Secure")
        manager.setCookie(root, "cf_clearance=; Max-Age=0; Path=/; Domain=${url.host}; Secure")
    }

    companion object {
        private const val CLEARANCE_COOKIE = "cf_clearance="
        private const val VERIFY_FAILED = "Cloudflare verification failed. Keep Mihon in the foreground and try again."
        private const val VERIFY_NOT_FINISHED = "Cloudflare verification did not finish. Keep Mihon in the foreground and try again."
        private val POLL_INTERVAL = 250.milliseconds
        private val SHOW_AFTER = 5.seconds
        private val SOLVE_TIMEOUT = 60.seconds
    }
}
