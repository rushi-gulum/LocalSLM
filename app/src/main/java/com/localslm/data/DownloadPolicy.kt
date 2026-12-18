package com.localslm.data

import java.net.URL
import javax.net.ssl.HttpsURLConnection

object DownloadPolicy {
    fun requireHttps(url: URL) {
        require(url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null) { "Only HTTPS downloads and redirects are allowed" }
    }

    /** Every hop is checked, rather than allowing platform-dependent redirect behavior. */
    fun open(url: String, offset: Long): HttpsURLConnection {
        var target = URL(url)
        repeat(6) {
            requireHttps(target)
            val connection = (target.openConnection() as HttpsURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 30000
                readTimeout = 15000
                setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
            }
            try {
                if (connection.responseCode !in listOf(301, 302, 303, 307, 308)) return connection
                val location = connection.getHeaderField("Location") ?: error("Redirect has no destination")
                target = URL(target, location)
                requireHttps(target)
            } catch (e: Exception) { connection.disconnect(); throw e }
            connection.disconnect()
        }
        error("Too many redirects")
    }

    fun rangeTotal(contentRange: String?, expectedOffset: Long): Long {
        val match = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(contentRange ?: "")
            ?: throw IllegalArgumentException("Invalid resume response")
        val (start, end, total) = match.destructured
        val first = start.toLong(); val last = end.toLong(); val size = total.toLong()
        require(first == expectedOffset && last >= first && last < size && size <= ModelIntegrity.MAX_MODEL_BYTES) {
            "Resume response does not match the requested range"
        }
        return size
    }
}
