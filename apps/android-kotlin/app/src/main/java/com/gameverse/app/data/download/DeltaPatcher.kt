package com.gameverse.app.data.download

import com.gameverse.app.core.AppConfig
import com.gameverse.app.data.model.optStringOrNull
import com.gameverse.app.data.remote.AttemptOutcome
import com.gameverse.app.data.remote.RetryPolicy
import org.json.JSONObject
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * Delta (incremental) package update: download only the difference
 * between the installed package and the target package, apply it to a
 * temporary file, verify, and atomically replace. Any doubt at any
 * step falls back to a full download; the installed base package is
 * never modified in place and never deleted by this code.
 *
 * The backend does not serve deltas yet. This is the client half plus
 * the wire format below, designed so the backend can adopt it without
 * a client change: when a manifest carries no delta block, [update]
 * goes straight to the full-download fallback (today's behaviour).
 *
 * ## Manifest fields (additive, e.g. a `delta` object beside the
 * existing package manifest; all hashes lowercase hex SHA-256)
 *  - `baseVersion` / `base`      version the delta applies to
 *  - `targetVersion` / `target`  version it produces
 *  - `baseSha256`   hash of the installed base file (strongly
 *                   recommended: lets the client refuse before
 *                   spending bandwidth; optional for compatibility)
 *  - `deltaUrl`     relative API path or absolute HTTPS URL
 *  - `deltaSha256`  hash of the patch file itself
 *  - `deltaSize`    patch size in bytes (Range-resume target)
 *  - `fullSha256`   hash of the complete target package (the same
 *                   value as the manifest `contentHash`)
 *  - `fullUrl`, `fullSize`  optional; `fullSize` lets the client skip
 *                   a delta that saves nothing
 *
 * ## Patch format `GVDELTA` v1 (all integers little-endian u64)
 * ```
 *  0  8 bytes  magic "GVDELTA" + version byte 0x01
 *  8  u64      baseSize
 * 16  u64      targetSize
 * 24  32 bytes base SHA-256 (raw)
 * 56  32 bytes target SHA-256 (raw)
 * 88  ops until END, then EOF exactly:
 *       0x01 COPY   u64 baseOffset, u64 length   (copy from base)
 *       0x02 INSERT u64 length, length raw bytes (literal new data)
 *       0x00 END
 * ```
 * The format is deliberately a copy/insert stream (the same shape as
 * bsdiff/xdelta output, without their encoders): any backend differ
 * that can emit copy/insert runs can produce it, and the client
 * applier stays small and fully bounds-checked. [DeltaPatchFormat.encode]
 * is a reference encoder (common prefix/suffix as COPY, middle as
 * INSERT); a production backend differ should emit finer-grained ops
 * for real savings, but even the reference encoder is correct.
 * Authenticity is NOT provided by the patch: trust comes from
 * `fullSha256` matching the signed package manifest, exactly like a
 * full download. A patch that produces anything else is discarded.
 */
data class DeltaManifest(
    val gameId: String = "",
    val baseVersion: String,
    val targetVersion: String,
    val baseSha256: String? = null,
    val deltaUrl: String,
    val deltaSha256: String,
    val deltaSize: Long,
    val fullSha256: String,
    val fullUrl: String? = null,
    val fullSize: Long = 0L,
) {
    companion object {
        /**
         * Parse a backend `delta` object. Returns null when absent or
         * missing the fields a delta cannot work without — the caller
         * then uses the full download, which is also today's path
         * while the backend serves no delta block.
         */
        fun fromJson(
            gameId: String,
            o: JSONObject?
        ): DeltaManifest? {
            if (o == null) return null
            val deltaUrl = o.optStringOrNull("deltaUrl") ?: return null
            val deltaSha256 = o.optStringOrNull("deltaSha256") ?: return null
            val fullSha256 = o.optStringOrNull("fullSha256") ?: return null
            val deltaSize = o.optLong("deltaSize", 0L)
            if (deltaSize <= 0) return null
            return DeltaManifest(
                gameId = gameId,
                baseVersion =
                    o.optStringOrNull("baseVersion")
                        ?: o.optStringOrNull("base") ?: "",
                targetVersion =
                    o.optStringOrNull("targetVersion")
                        ?: o.optStringOrNull("target") ?: "",
                baseSha256 = o.optStringOrNull("baseSha256"),
                deltaUrl = deltaUrl,
                deltaSha256 = deltaSha256,
                deltaSize = deltaSize,
                fullSha256 = fullSha256,
                fullUrl = o.optStringOrNull("fullUrl"),
                fullSize = o.optLong("fullSize", 0L),
            )
        }
    }
}

sealed interface DeltaResult {
    /** [usedDelta] false means the full-download fallback produced it. */
    data class Success(
        val file: File,
        val usedDelta: Boolean,
        val targetVersion: String,
    ) : DeltaResult

    data class Failure(val message: String, val fallbackAttempted: Boolean) : DeltaResult

    data object Cancelled : DeltaResult
}

/**
 * Full-package fallback. Contract: install the verified complete
 * target package at the `targetFile` the caller passed to
 * [DeltaPatcher.update] and return true only on success. The existing
 * `HttpGameDownloadManager.download(manifest, token, onProgress)`
 * satisfies this when `targetFile` is its `package.json` (it verifies
 * hash + signature and renames atomically itself); the adapter is a
 * one-line lambda at the integration site, so signature policy stays
 * in exactly one place.
 */
fun interface FullDownloadFallback {
    fun downloadFull(onProgress: (DownloadProgress) -> Unit): Boolean
}

/** Downloads a patch file to a resumable `.part` file. Faked in tests. */
fun interface DeltaDownloader {
    fun download(
        url: String,
        partFile: File,
        expectedSize: Long,
        token: String?,
        onProgress: (downloaded: Long, total: Long) -> Unit,
        isCancelled: () -> Boolean,
    ): DeltaDownloadOutcome
}

sealed interface DeltaDownloadOutcome {
    data object Success : DeltaDownloadOutcome

    data class Failure(
        val message: String,
        val httpStatus: Int? = null,
        /** Set when the failure was an IOException (retryable). */
        val cause: Throwable? = null,
        /** Parsed Retry-After hint, when the server sent one. */
        val retryAfterMs: Long? = null,
    ) : DeltaDownloadOutcome

    data object Cancelled : DeltaDownloadOutcome
}

class DeltaPatchException(message: String) : Exception(message)

/** `GVDELTA` v1 header/encoder/applier. See file doc for the format. */
object DeltaPatchFormat {
    const val HEADER_SIZE = 88

    /** Sanity cap; real packages are far below this. */
    const val MAX_PACKAGE_BYTES: Long = 1L shl 30

    private val MAGIC =
        byteArrayOf(
            'G'.code.toByte(),
            'V'.code.toByte(),
            'D'.code.toByte(),
            'E'.code.toByte(),
            'L'.code.toByte(),
            'T'.code.toByte(),
            'A'.code.toByte(),
            1,
        )
    private const val OP_END: Int = 0x00
    private const val OP_COPY: Int = 0x01
    private const val OP_INSERT: Int = 0x02

    data class Header(
        val baseSize: Long,
        val targetSize: Long,
        val baseSha256: String,
        val targetSha256: String,
    )

    /** Reference encoder: COPY common prefix/suffix, INSERT the middle. */
    fun encode(
        base: ByteArray,
        target: ByteArray
    ): ByteArray {
        var prefix = 0
        val maxPrefix = minOf(base.size, target.size)
        while (prefix < maxPrefix && base[prefix] == target[prefix]) prefix++
        var suffix = 0
        while (suffix < minOf(base.size, target.size) - prefix &&
            base[base.size - 1 - suffix] == target[target.size - 1 - suffix]
        ) {
            suffix++
        }
        val out = java.io.ByteArrayOutputStream()
        out.write(MAGIC)
        writeU64(out, base.size.toLong())
        writeU64(out, target.size.toLong())
        out.write(Sha256.hexToBytes(Sha256.hex(base))!!)
        out.write(Sha256.hexToBytes(Sha256.hex(target))!!)
        if (prefix > 0) {
            out.write(OP_COPY)
            writeU64(out, 0L)
            writeU64(out, prefix.toLong())
        }
        val insertLength = target.size - prefix - suffix
        if (insertLength > 0) {
            out.write(OP_INSERT)
            writeU64(out, insertLength.toLong())
            out.write(target, prefix, insertLength)
        }
        if (suffix > 0) {
            out.write(OP_COPY)
            writeU64(out, (base.size - suffix).toLong())
            writeU64(out, suffix.toLong())
        }
        out.write(OP_END)
        return out.toByteArray()
    }

    /** Parse only the header; null when the file is not a v1 patch. */
    fun readHeader(patchFile: File): Header? {
        if (!patchFile.isFile || patchFile.length() < HEADER_SIZE + 1) return null
        return try {
            FileInputStream(patchFile).use { input ->
                val head = ByteArray(HEADER_SIZE)
                var read = 0
                while (read < HEADER_SIZE) {
                    val n = input.read(head, read, HEADER_SIZE - read)
                    if (n < 0) return null
                    read += n
                }
                parseHeader(head)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun parseHeader(head: ByteArray): Header? {
        if (head.size < HEADER_SIZE) return null
        for (i in MAGIC.indices) if (head[i] != MAGIC[i]) return null
        val baseSize = readU64(head, 8)
        val targetSize = readU64(head, 16)
        if (baseSize < 0 || baseSize > MAX_PACKAGE_BYTES) return null
        if (targetSize < 0 || targetSize > MAX_PACKAGE_BYTES) return null
        return Header(
            baseSize = baseSize,
            targetSize = targetSize,
            baseSha256 = Sha256.bytesToHex(head.copyOfRange(24, 56)),
            targetSha256 = Sha256.bytesToHex(head.copyOfRange(56, 88)),
        )
    }

    /**
     * Apply [patchFile] to [baseFile], writing ONLY to [outputFile]
     * (which must differ from both). Verifies base size+hash before
     * writing and output size+hash after; on any corruption throws
     * [DeltaPatchException] and deletes the partial output. The base
     * file is opened read-only and is never modified.
     */
    // detekt: Patch apply state machine with per-op validation.
    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    fun apply(
        baseFile: File,
        patchFile: File,
        outputFile: File,
        isCancelled: () -> Boolean = { false },
    ): Header {
        val basePath = baseFile.canonicalPath
        require(outputFile.canonicalPath != basePath) {
            "delta output must not be the base file (never patch in place)"
        }
        require(outputFile.canonicalPath != patchFile.canonicalPath) {
            "delta output must not be the patch file"
        }
        val header =
            readHeader(patchFile)
                ?: throw DeltaPatchException("Patch header invalid")
        if (!baseFile.isFile || baseFile.length() != header.baseSize) {
            throw DeltaPatchException("Base package size does not match patch")
        }
        if (!Sha256.matches(baseFile, header.baseSha256)) {
            throw DeltaPatchException("Base package hash does not match patch")
        }
        outputFile.parentFile?.mkdirs()
        try {
            DataInputStream(FileInputStream(patchFile).buffered()).use { patch ->
                patch.skipBytes(HEADER_SIZE)
                RandomAccessFile(baseFile, "r").use { base ->
                    FileOutputStream(outputFile).use { output ->
                        var written = 0L
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (isCancelled()) {
                                throw DeltaPatchException("Delta apply cancelled")
                            }
                            when (val op = patch.read()) {
                                OP_END -> {
                                    if (patch.read() != -1) {
                                        throw DeltaPatchException("Trailing bytes after patch END")
                                    }
                                    if (written != header.targetSize) {
                                        throw DeltaPatchException(
                                            "Patch produced $written of ${header.targetSize} bytes",
                                        )
                                    }
                                    output.fd.sync()
                                    return@use
                                }
                                OP_COPY -> {
                                    val offset = readU64(patch)
                                    val length = readU64(patch)
                                    if (offset < 0 || length < 0 ||
                                        offset > header.baseSize ||
                                        length > header.baseSize - offset
                                    ) {
                                        throw DeltaPatchException("COPY outside base package")
                                    }
                                    checkFits(written, length, header.targetSize)
                                    base.seek(offset)
                                    var remaining = length
                                    while (remaining > 0) {
                                        if (isCancelled()) {
                                            throw DeltaPatchException("Delta apply cancelled")
                                        }
                                        val chunk = minOf(remaining, buffer.size.toLong()).toInt()
                                        val n = base.read(buffer, 0, chunk)
                                        if (n < 0) throw DeltaPatchException("Base package truncated")
                                        output.write(buffer, 0, n)
                                        remaining -= n
                                        written += n
                                    }
                                }
                                OP_INSERT -> {
                                    val length = readU64(patch)
                                    if (length < 0) {
                                        throw DeltaPatchException("INSERT length invalid")
                                    }
                                    checkFits(written, length, header.targetSize)
                                    var remaining = length
                                    while (remaining > 0) {
                                        if (isCancelled()) {
                                            throw DeltaPatchException("Delta apply cancelled")
                                        }
                                        val chunk = minOf(remaining, buffer.size.toLong()).toInt()
                                        val n = patch.read(buffer, 0, chunk)
                                        if (n < 0) throw DeltaPatchException("Patch truncated in INSERT")
                                        output.write(buffer, 0, n)
                                        remaining -= n
                                        written += n
                                    }
                                }
                                -1 -> throw DeltaPatchException("Patch truncated before END")
                                else -> throw DeltaPatchException("Unknown patch op $op")
                            }
                        }
                    }
                }
            }
        } catch (e: DeltaPatchException) {
            outputFile.delete()
            throw e
        } catch (e: EOFException) {
            outputFile.delete()
            throw DeltaPatchException("Patch truncated")
        } catch (e: IOException) {
            outputFile.delete()
            throw DeltaPatchException("Delta apply I/O failed: ${e.message}")
        }
        if (outputFile.length() != header.targetSize ||
            !Sha256.matches(outputFile, header.targetSha256)
        ) {
            outputFile.delete()
            throw DeltaPatchException("Patched package hash mismatch")
        }
        return header
    }

    private fun checkFits(
        written: Long,
        length: Long,
        targetSize: Long
    ) {
        if (length > targetSize - written) {
            throw DeltaPatchException("Patch output exceeds target size")
        }
    }

    private fun writeU64(
        out: java.io.OutputStream,
        value: Long
    ) {
        for (i in 0 until 8) out.write(((value ushr (8 * i)) and 0xFF).toInt())
    }

    private fun readU64(
        bytes: ByteArray,
        offset: Int
    ): Long {
        var value = 0L
        for (i in 0 until 8) {
            value = value or ((bytes[offset + i].toLong() and 0xFF) shl (8 * i))
        }
        return value
    }

    private fun readU64(input: DataInputStream): Long {
        var value = 0L
        for (i in 0 until 8) {
            val b = input.read()
            if (b < 0) throw EOFException()
            value = value or (b.toLong() shl (8 * i))
        }
        return value
    }
}

/**
 * Range-resumable patch downloader, mirroring `HttpGameDownloadManager`
 * patterns: relative paths resolve against the API base, absolute
 * URLs must be HTTPS, the session token is sent only to the API host,
 * a 206 resume must start exactly at the `.part` length, and a 200
 * restarts from zero. Weak-network retries (see [RetryPolicy]) wrap
 * each attempt; every retry resumes from the grown `.part` file, so
 * progress is never thrown away on a flaky link.
 */
class HttpRangeDeltaDownloader(
    private val baseUrl: String = AppConfig.API_BASE_URL,
    private val retryPolicy: RetryPolicy = RetryPolicy(),
) : DeltaDownloader {
    override fun download(
        url: String,
        partFile: File,
        expectedSize: Long,
        token: String?,
        onProgress: (downloaded: Long, total: Long) -> Unit,
        isCancelled: () -> Boolean,
    ): DeltaDownloadOutcome {
        partFile.parentFile?.mkdirs()
        if (expectedSize > 0 && partFile.isFile) {
            when {
                partFile.length() == expectedSize -> {
                    onProgress(expectedSize, expectedSize)
                    return DeltaDownloadOutcome.Success
                }
                partFile.length() > expectedSize -> partFile.delete()
            }
        }
        return retryPolicy.execute(method = "GET", retrySafe = true) {
            when (val outcome = attemptOnce(url, partFile, expectedSize, token, onProgress, isCancelled)) {
                is DeltaDownloadOutcome.Success,
                is DeltaDownloadOutcome.Cancelled,
                -> AttemptOutcome.Success(outcome)
                is DeltaDownloadOutcome.Failure ->
                    AttemptOutcome.Failure(
                        value = outcome,
                        httpStatus = outcome.httpStatus,
                        error = outcome.cause,
                        retryAfterMs = outcome.retryAfterMs,
                    )
            }
        }
    }

    // detekt: Guard-clause validation.
    @Suppress("ReturnCount")
    private fun attemptOnce(
        url: String,
        partFile: File,
        expectedSize: Long,
        token: String?,
        onProgress: (downloaded: Long, total: Long) -> Unit,
        isCancelled: () -> Boolean,
    ): DeltaDownloadOutcome {
        val resolved =
            resolveUrl(url)
                ?: return DeltaDownloadOutcome.Failure("Delta download URL is not trusted")
        val alreadyHave = if (partFile.isFile) partFile.length() else 0L
        var connection: HttpURLConnection? = null
        return try {
            connection =
                (URL(resolved).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "GameVerse-Android/${AppConfig.APP_VERSION}")
                    setRequestProperty("X-GameVerse-Client", "android-kotlin")
                    if (token != null && sameHost(resolved, baseUrl)) {
                        setRequestProperty("Authorization", "Bearer $token")
                    }
                    if (alreadyHave > 0) setRequestProperty("Range", "bytes=$alreadyHave-")
                }
            val status = connection.responseCode
            if (status == 416 && alreadyHave > 0) {
                // Server no longer has bytes at our offset (patch was
                // replaced). Discard and let the caller fall back;
                // the next update starts the patch from zero.
                partFile.delete()
                return DeltaDownloadOutcome.Failure(
                    "Server rejected delta resume offset — partial delta discarded",
                )
            }
            val append = status == HttpURLConnection.HTTP_PARTIAL && alreadyHave > 0
            if (status != HttpURLConnection.HTTP_OK && !append) {
                return DeltaDownloadOutcome.Failure(
                    "Delta download failed (HTTP $status)",
                    httpStatus = status,
                    retryAfterMs =
                        RetryPolicy.parseRetryAfterMs(
                            connection.getHeaderField("Retry-After"),
                        ),
                )
            }
            if (append) {
                val range = connection.getHeaderField("Content-Range") ?: ""
                if (!range.startsWith("bytes $alreadyHave-")) {
                    partFile.delete()
                    return DeltaDownloadOutcome.Failure(
                        "Server resumed delta at the wrong offset — partial discarded",
                    )
                }
            }
            val total =
                when {
                    expectedSize > 0 -> expectedSize
                    connection.contentLengthLong > 0 ->
                        connection.contentLengthLong + if (append) alreadyHave else 0L
                    else -> 0L
                }
            var downloaded = if (append) alreadyHave else 0L
            onProgress(downloaded, total)
            connection.inputStream.use { input ->
                FileOutputStream(partFile, append).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) return DeltaDownloadOutcome.Cancelled
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                }
            }
            DeltaDownloadOutcome.Success
        } catch (e: IOException) {
            // .part is kept; the retry (or the next update) resumes it.
            DeltaDownloadOutcome.Failure(
                e.message ?: "Delta download failed",
                cause = e,
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun resolveUrl(downloadUrl: String): String? {
        if (downloadUrl.startsWith("/")) return baseUrl.trimEnd('/') + downloadUrl
        val parsed =
            try {
                URL(downloadUrl)
            } catch (e: Exception) {
                return null
            }
        return if (parsed.protocol == "https") downloadUrl else null
    }

    private fun sameHost(
        a: String,
        b: String
    ): Boolean =
        try {
            URL(a).host.equals(URL(b).host, ignoreCase = true)
        } catch (e: Exception) {
            false
        }
}

/**
 * Orchestrates one delta update. Blocking; call from Dispatchers.IO.
 * See the file doc for the format, manifest fields and fallback rules.
 */
class DeltaPatcher(
    private val downloader: DeltaDownloader = HttpRangeDeltaDownloader(),
) {
    // detekt: Delta update orchestration: manifest validation + fallback paths.
    @Suppress("CyclomaticComplexMethod", "ReturnCount", "ComplexCondition")
    fun update(
        manifest: DeltaManifest?,
        baseFile: File,
        targetFile: File,
        token: String? = null,
        fallback: FullDownloadFallback? = null,
        onProgress: (DownloadProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): DeltaResult {
        val throttle = ProgressThrottle(sink = onProgress)
        val gameId = manifest?.gameId ?: ""

        fun fallbackOrFail(reason: String): DeltaResult {
            if (isCancelled()) return DeltaResult.Cancelled
            if (fallback == null) return DeltaResult.Failure(reason, fallbackAttempted = false)
            throttle.reset()
            val ok =
                try {
                    fallback.downloadFull(throttle)
                } catch (e: Exception) {
                    return DeltaResult.Failure(
                        "$reason; full download failed: ${e.message}",
                        fallbackAttempted = true,
                    )
                }
            if (!ok || !targetFile.isFile) {
                return DeltaResult.Failure(
                    "$reason; full download did not install a package",
                    fallbackAttempted = true,
                )
            }
            // When the manifest gave a usable target hash, the fallback
            // result must match it; otherwise trust the fallback's own
            // verification (the existing manager verifies hash+signature).
            val fullSha = manifest?.fullSha256
            if (Sha256.isHexDigest(fullSha) && !Sha256.matches(targetFile, fullSha)) {
                return DeltaResult.Failure(
                    "$reason; full download hash does not match target manifest",
                    fallbackAttempted = true,
                )
            }
            return DeltaResult.Success(
                file = targetFile,
                usedDelta = false,
                targetVersion = manifest?.targetVersion ?: "",
            )
        }

        if (manifest == null) {
            return fallbackOrFail("No delta available for this update")
        }
        if (manifest.deltaUrl.isBlank() ||
            !Sha256.isHexDigest(manifest.deltaSha256) ||
            !Sha256.isHexDigest(manifest.fullSha256) ||
            manifest.deltaSize <= 0 ||
            (manifest.baseSha256 != null && !Sha256.isHexDigest(manifest.baseSha256))
        ) {
            return fallbackOrFail("Delta manifest is malformed")
        }
        if (!baseFile.isFile) {
            return fallbackOrFail("Installed base package is missing")
        }
        if (manifest.baseSha256 != null &&
            !Sha256.matches(baseFile, manifest.baseSha256)
        ) {
            // Refuse before spending bandwidth: this delta was built
            // against a different base than the one installed.
            return fallbackOrFail("Installed package does not match delta base")
        }
        if (manifest.fullSize > 0 && manifest.deltaSize >= manifest.fullSize) {
            return fallbackOrFail("Delta is not smaller than the full package")
        }
        if (isCancelled()) return DeltaResult.Cancelled

        val targetDir = targetFile.parentFile ?: File(".")
        targetDir.mkdirs()
        val deltaPart = File(targetDir, targetFile.name + ".delta.part")
        val tempFile =
            File(
                targetDir,
                targetFile.name + ".tmp-" + System.nanoTime(),
            )

        when (
            val outcome =
                downloader.download(
                    url = manifest.deltaUrl,
                    partFile = deltaPart,
                    expectedSize = manifest.deltaSize,
                    token = token,
                    onProgress = { downloaded, total ->
                        throttle(
                            DownloadProgress(
                                gameId,
                                downloaded,
                                if (total > 0) total else manifest.deltaSize,
                            ),
                        )
                    },
                    isCancelled = isCancelled,
                )
        ) {
            is DeltaDownloadOutcome.Cancelled -> return DeltaResult.Cancelled
            is DeltaDownloadOutcome.Failure -> {
                // Keep the .part: a later attempt resumes it. The full
                // fallback still runs now so the player is not stuck.
                return fallbackOrFail(outcome.message)
            }
            is DeltaDownloadOutcome.Success -> Unit
        }

        if (deltaPart.length() != manifest.deltaSize) {
            if (deltaPart.length() > manifest.deltaSize) deltaPart.delete()
            return fallbackOrFail(
                "Delta size mismatch (${deltaPart.length()} != ${manifest.deltaSize} bytes)",
            )
        }
        if (!Sha256.matches(deltaPart, manifest.deltaSha256)) {
            // Corrupt patch: resuming it can never become valid.
            deltaPart.delete()
            return fallbackOrFail("Delta hash mismatch — patch discarded")
        }
        val header = DeltaPatchFormat.readHeader(deltaPart)
        if (header == null ||
            !header.targetSha256.equals(manifest.fullSha256, ignoreCase = true) ||
            header.baseSize != baseFile.length() ||
            (
                manifest.baseSha256 != null &&
                    !header.baseSha256.equals(manifest.baseSha256, ignoreCase = true)
            )
        ) {
            deltaPart.delete()
            return fallbackOrFail("Delta patch does not match its manifest")
        }

        try {
            DeltaPatchFormat.apply(baseFile, deltaPart, tempFile, isCancelled)
        } catch (e: DeltaPatchException) {
            tempFile.delete()
            if (isCancelled()) return DeltaResult.Cancelled
            deltaPart.delete()
            return fallbackOrFail(e.message ?: "Delta apply failed")
        }

        if (!Sha256.matches(tempFile, manifest.fullSha256)) {
            tempFile.delete()
            deltaPart.delete()
            return fallbackOrFail("Patched package hash mismatch — patch discarded")
        }
        AtomicFiles.sync(tempFile)
        if (!AtomicFiles.replace(tempFile, targetFile)) {
            tempFile.delete()
            return fallbackOrFail("Could not finalize patched package")
        }
        deltaPart.delete()
        throttle(DownloadProgress(gameId, manifest.deltaSize, manifest.deltaSize))
        return DeltaResult.Success(
            file = targetFile,
            usedDelta = true,
            targetVersion = manifest.targetVersion,
        )
    }
}
