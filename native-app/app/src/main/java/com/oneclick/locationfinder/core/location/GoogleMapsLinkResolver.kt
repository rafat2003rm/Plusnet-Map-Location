package com.oneclick.locationfinder.core.location

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI

/**
 * v3.3.13: pure HTTPS-only + host-allowlist gate for Google Maps link
 * resolution (SSRF hardening). Deliberately pure (java.net only) and
 * JVM-unit-tested — [GoogleMapsLinkResolver] consults it for the INITIAL
 * url AND for every redirect `Location` header before connecting.
 */
object GoogleMapsLinkPolicy {

    /**
     * The ONLY hosts a resolution may ever connect to. Everything else —
     * lookalikes (`maps.app.goo.gl.evil.com`), userinfo tricks
     * (`https://goo.gl@evil.com`), trailing-dot hosts, non-Google domains —
     * is rejected before any socket is opened.
     */
    val ALLOWED_HOSTS: Set<String> = setOf(
        "maps.app.goo.gl",
        "goo.gl",
        "google.com",
        "www.google.com",
        "maps.google.com",
        "m.google.com",
    )

    /** Maximum redirect hops followed before giving up (directive: max 5). */
    const val MAX_REDIRECTS = 5

    /** Connect AND read timeout per hop, in milliseconds. */
    const val TIMEOUT_MS = 5_000

    /** Hard cap on the final page body inspected for coordinates (64 KB). */
    const val MAX_BODY_BYTES = 64 * 1024

    /** Generic, identifier-free User-Agent (same posture as the updater). */
    const val USER_AGENT = "PluswebLocation (Android)"

    /**
     * True only for a strict `https://` URL whose host is on
     * [ALLOWED_HOSTS] (case-insensitive), with no userinfo and no port
     * other than the implicit/443 HTTPS port. Never throws.
     */
    fun isAllowedUrl(rawUrl: String): Boolean {
        if (rawUrl.isBlank()) return false
        if (!rawUrl.startsWith("https://", ignoreCase = true)) return false
        return runCatching {
            val uri = URI(rawUrl)
            val scheme = uri.scheme?.lowercase() ?: return@runCatching false
            if (scheme != "https") return@runCatching false
            val host = uri.host?.lowercase() ?: return@runCatching false
            if (host !in ALLOWED_HOSTS) return@runCatching false
            // `https://user@host/` and explicit non-HTTPS ports are rejected.
            if (uri.userInfo != null) return@runCatching false
            val port = uri.port
            port == -1 || port == 443
        }.getOrDefault(false)
    }
}

/** Why a Google Maps link could not be resolved to coordinates. */
enum class GoogleLinkResolveFailure {
    /** Not https, or the host is not on the strict allowlist. */
    INSECURE_OR_DISALLOWED,

    /** Offline / DNS / timeout / TLS — degradable, retryable. */
    NETWORK,

    /** The short link no longer exists (404/410). */
    LINK_NOT_FOUND,

    /** More than [GoogleMapsLinkPolicy.MAX_REDIRECTS] hops. */
    TOO_MANY_REDIRECTS,

    /** The page loaded but carries no coordinates anywhere. */
    NO_COORDINATES,

    /** Any other non-2xx/3xx HTTP status. */
    HTTP_ERROR,
}

sealed interface ResolvedGoogleLink {
    data class Resolved(val latitude: Double, val longitude: Double) : ResolvedGoogleLink
    data class Failed(val reason: GoogleLinkResolveFailure) : ResolvedGoogleLink
}

/**
 * v3.3.13: safe short-link resolver for `maps.app.goo.gl` / `goo.gl` Google
 * Maps links. Runs ONLY on [Dispatchers.IO] (every blocking step is inside
 * [withContext]); [CancellationException] is always rethrown.
 *
 * Safety contract (SSRF hardening):
 * - strict HTTPS-only + host allowlist ([GoogleMapsLinkPolicy.isAllowedUrl])
 *   enforced on the initial URL AND on every redirect `Location` header
 *   (resolved against the current URL first) BEFORE connecting to it;
 * - `instanceFollowRedirects = false` — redirects are followed manually,
 *   hop-by-hop, max [GoogleMapsLinkPolicy.MAX_REDIRECTS] hops, 5 s
 *   connect/read timeouts;
 * - the moment a redirect URL carries coordinates parseable by
 *   [LocationInputParser], resolution STOPS and returns them — the page
 *   body is never downloaded;
 * - only a final page whose URL still omits coordinates is read, at most
 *   [GoogleMapsLinkPolicy.MAX_BODY_BYTES] bytes, checked for canonical /
 *   meta / embed / pin coordinate patterns.
 *
 * No customer data ever leaves the device: the only thing sent anywhere is
 * the user-pasted link itself, in a generic User-Agent-free-of-identifiers
 * HTTPS GET.
 */
class GoogleMapsLinkResolver {

    suspend fun resolve(url: String): ResolvedGoogleLink = withContext(Dispatchers.IO) {
        try {
            resolveBlocking(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Never swallow silently: log the class only (no URLs, no data).
            Log.w(TAG, "Maps link resolve failed: ${e.javaClass.simpleName}")
            ResolvedGoogleLink.Failed(GoogleLinkResolveFailure.NETWORK)
        }
    }

    private fun resolveBlocking(url: String): ResolvedGoogleLink {
        var current = url
        var hops = 0
        while (true) {
            // Enforced BEFORE every connection — initial URL and each hop.
            if (!GoogleMapsLinkPolicy.isAllowedUrl(current)) {
                return ResolvedGoogleLink.Failed(GoogleLinkResolveFailure.INSECURE_OR_DISALLOWED)
            }
            val connection = (URI(current).toURL().openConnection()) as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = GoogleMapsLinkPolicy.TIMEOUT_MS
                connection.readTimeout = GoogleMapsLinkPolicy.TIMEOUT_MS
                connection.setRequestProperty("User-Agent", GoogleMapsLinkPolicy.USER_AGENT)
                connection.setRequestProperty("Accept", "text/html")
                val status = connection.responseCode
                val location = connection.getHeaderField("Location")
                if (status in 300..399) {
                    if (location.isNullOrBlank()) {
                        return ResolvedGoogleLink.Failed(GoogleLinkResolveFailure.HTTP_ERROR)
                    }
                    if (hops >= GoogleMapsLinkPolicy.MAX_REDIRECTS) {
                        return ResolvedGoogleLink.Failed(GoogleLinkResolveFailure.TOO_MANY_REDIRECTS)
                    }
                    val next = runCatching { URI(current).resolve(location).toString() }
                        .getOrNull()
                        ?: return ResolvedGoogleLink.Failed(GoogleLinkResolveFailure.INSECURE_OR_DISALLOWED)
                    // Coordinates in the redirect target win immediately —
                    // never download the page body for them.
                    val parsed = LocationInputParser.parse(next)
                    if (parsed is LocationParseResult.Parsed) {
                        return ResolvedGoogleLink.Resolved(parsed.latitude, parsed.longitude)
                    }
                    current = next
                    hops++
                    continue
                }
                if (status == 404 || status == 410) {
                    return ResolvedGoogleLink.Failed(GoogleLinkResolveFailure.LINK_NOT_FOUND)
                }
                if (status !in 200..299) {
                    return ResolvedGoogleLink.Failed(GoogleLinkResolveFailure.HTTP_ERROR)
                }
                // Final page: bounded 64 KB read, then coordinate patterns
                // (canonical link / meta / embed / !3d!4d pin in the HTML).
                val body = readBounded(connection)
                val parsed = LocationInputParser.parse(body)
                return if (parsed is LocationParseResult.Parsed) {
                    ResolvedGoogleLink.Resolved(parsed.latitude, parsed.longitude)
                } else {
                    ResolvedGoogleLink.Failed(GoogleLinkResolveFailure.NO_COORDINATES)
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    /** Reads at most [GoogleMapsLinkPolicy.MAX_BODY_BYTES] bytes as UTF-8. */
    private fun readBounded(connection: HttpURLConnection): String {
        val out = ByteArrayOutputStream(8 * 1024)
        val buffer = ByteArray(8 * 1024)
        connection.inputStream.use { input ->
            var total = 0
            while (total < GoogleMapsLinkPolicy.MAX_BODY_BYTES) {
                val requested = minOf(buffer.size, GoogleMapsLinkPolicy.MAX_BODY_BYTES - total)
                val read = input.read(buffer, 0, requested)
                if (read <= 0) break
                out.write(buffer, 0, read)
                total += read
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private companion object {
        const val TAG = "PluswebMapsLink"
    }
}