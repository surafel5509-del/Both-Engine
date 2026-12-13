package com.ugse.studio.export

import com.ugse.studio.core.JsonObject
import com.ugse.studio.core.JsonParser
import com.ugse.studio.core.str
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Client for a **real** remote build server.
 *
 * There is no bundled CI and no fake success: the studio uploads the exported
 * project zip to the endpoint the user configures, and reports exactly what the
 * server returns. The expected contract is a tiny HTTP service (documented in
 * `docs/BUILD_AND_SIGNING.md`) that runs `gradlew assembleDebug`, then answers:
 *
 *   POST <endpoint>            multipart/form-data, field "project" = zip
 *   200 OK  application/json   {"status":"ok","artifact":"<url>","log":"<text>"}
 *   4xx/5xx application/json   {"status":"failed","log":"<text>"}
 *
 * HTTPS is required unless the host is a loopback address, so a game project is
 * never sent over plaintext to a remote machine.
 */
class RemoteBuildClient {

    data class Response(
        val success: Boolean,
        val message: String,
        /** Direct download URL for the APK, when the server produced one. */
        val artifactUrl: String?,
        /** Full build log returned by the server, shown verbatim. */
        val log: String,
        val httpCode: Int,
        val durationMs: Long
    )

    fun endpointError(endpoint: String): String? {
        val trimmed = endpoint.trim()
        if (trimmed.isEmpty()) return "Enter the build server URL first"
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return "URL must start with https:// (or http:// for a local server)"
        }
        val isLocal = trimmed.startsWith("http://") &&
            (trimmed.contains("localhost") || trimmed.contains("127.0.0.1") || trimmed.contains("10.0.2.2"))
        if (trimmed.startsWith("http://") && !isLocal) {
            return "Use https:// for remote servers - game projects must not be uploaded in clear text"
        }
        return null
    }

    /**
     * Uploads [zipFile] and waits for the server. Runs off the main thread; the
     * caller owns threading and cancellation.
     */
    fun submit(
        endpoint: String,
        zipFile: File,
        variant: String = "debug",
        onProgress: (String) -> Unit = {}
    ): Response {
        val started = System.currentTimeMillis()
        endpointError(endpoint)?.let {
            return Response(false, it, null, "", 0, 0)
        }
        val boundary = "----UgseBoundary${System.nanoTime()}"
        val url = URL(endpoint.trim())
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 15 * 60 * 1000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Ugse-Variant", variant)
            setRequestProperty("User-Agent", "UltimateGameStudioEngine/1.0")
        }
        onProgress("Uploading ${zipFile.length() / 1024} KB…")
        try {
            connection.outputStream.buffered().use { out ->
                fun writeText(text: String) = out.write(text.toByteArray(Charsets.UTF_8))
                writeText("--$boundary\r\n")
                writeText("Content-Disposition: form-data; name=\"variant\"\r\n\r\n$variant\r\n")
                writeText("--$boundary\r\n")
                writeText(
                    "Content-Disposition: form-data; name=\"project\"; " +
                        "filename=\"${zipFile.name}\"\r\nContent-Type: application/zip\r\n\r\n"
                )
                zipFile.inputStream().use { it.copyTo(out, 64 * 1024) }
                writeText("\r\n--$boundary--\r\n")
            }
            onProgress("Waiting for the build server…")
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val duration = System.currentTimeMillis() - started
            val json = runCatching { JsonParser.parse(body) as? JsonObject }.getOrNull()
            val status = json?.str("status") ?: if (code in 200..299) "ok" else "failed"
            val log = json?.str("log") ?: body.take(8000)
            val artifact = json?.str("artifact")
            val success = code in 200..299 && status.equals("ok", true) && !artifact.isNullOrBlank()
            val message = when {
                success -> "Build succeeded"
                !json?.str("error").isNullOrBlank() -> json?.str("error") ?: "Build failed"
                code !in 200..299 -> "Server responded $code"
                artifact.isNullOrBlank() -> "Server reported success but returned no artifact URL"
                else -> "Build failed (status=$status)"
            }
            return Response(success, message, artifact, log, code, duration)
        } catch (e: IOException) {
            return Response(
                false,
                "Could not reach the build server: ${e.message ?: e::class.java.simpleName}",
                null, "", 0, System.currentTimeMillis() - started
            )
        } finally {
            connection.disconnect()
        }
    }

    /** Downloads the built APK. Returns the written file or throws. */
    fun download(artifactUrl: String, target: File, onProgress: (String) -> Unit = {}): File {
        val url = URL(artifactUrl)
        if (url.protocol != "https" && url.protocol != "http") {
            throw IOException("Unsupported artifact URL scheme '${url.protocol}'")
        }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 5 * 60 * 1000
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Download failed with HTTP $code")
            val length = connection.contentLengthLong
            target.parentFile?.mkdirs()
            var written = 0L
            connection.inputStream.use { input ->
                target.outputStream().buffered().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        written += read
                        out.write(buffer, 0, read)
                        if (length > 0) {
                            onProgress("Downloading… ${(written * 100 / length)}%")
                        }
                    }
                }
            }
            return target
        } finally {
            connection.disconnect()
        }
    }
}
