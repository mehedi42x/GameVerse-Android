package com.gameverse.app.data.download

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream

class DeltaPatcherTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val baseBytes =
        ("GVPKG-common-prefix-" + "A".repeat(500) + "-common-suffix").toByteArray()
    private val targetBytes =
        ("GVPKG-common-prefix-" + "B".repeat(300) + "-common-suffix").toByteArray()

    private fun manifest(
        patch: ByteArray,
        base: ByteArray = baseBytes,
        target: ByteArray = targetBytes,
        fullSize: Long = target.size + 10_000L,
    ): DeltaManifest =
        DeltaManifest(
            gameId = "game-1",
            baseVersion = "1.0.0",
            targetVersion = "2.0.0",
            baseSha256 = Sha256.hex(base),
            deltaUrl = "/api/games/game-1/package/delta",
            deltaSha256 = Sha256.hex(patch),
            deltaSize = patch.size.toLong(),
            fullSha256 = Sha256.hex(target),
            fullSize = fullSize,
        )

    /** Fake downloader: writes [patch], resuming from existing .part. */
    private class FakeDownloader(
        private val patch: ByteArray,
        private val outcome: DeltaDownloadOutcome = DeltaDownloadOutcome.Success,
        private val writeBytes: Int = Int.MAX_VALUE,
    ) : DeltaDownloader {
        var calls = 0
        var resumedFrom = -1L

        override fun download(
            url: String,
            partFile: File,
            expectedSize: Long,
            token: String?,
            onProgress: (Long, Long) -> Unit,
            isCancelled: () -> Boolean,
        ): DeltaDownloadOutcome {
            calls++
            val existing = if (partFile.isFile) partFile.length().toInt() else 0
            resumedFrom = existing.toLong()
            val end = minOf(patch.size.toLong(), existing.toLong() + writeBytes).toInt()
            if (end > existing) {
                FileOutputStream(partFile, existing > 0).use {
                    it.write(patch, existing, end - existing)
                }
            }
            onProgress(end.toLong(), expectedSize)
            return outcome
        }
    }

    // ---- hash + atomic primitives ------------------------------------

    @Test
    fun `sha256 known vector and malformed digest handling`() {
        // FIPS 180-2 example: SHA-256("abc").
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.hex("abc".toByteArray()),
        )
        val file = tmp.newFile("pkg.bin").apply { writeBytes("abc".toByteArray()) }
        assertTrue(Sha256.matches(file, Sha256.hex("abc".toByteArray())))
        assertFalse(Sha256.matches(file, "not-a-hash"))
        assertFalse(Sha256.matches(file, null))
        assertFalse(Sha256.matches(File(tmp.root, "missing"), Sha256.hex("abc".toByteArray())))
    }

    @Test
    fun `atomic replace swaps content and consumes temp`() {
        val target = tmp.newFile("package.json").apply { writeText("old") }
        val temp = File(tmp.root, "package.json.tmp-1").apply { writeText("new-content") }
        assertTrue(AtomicFiles.replace(temp, target))
        assertEquals("new-content", target.readText())
        assertFalse(temp.exists())
    }

    @Test
    fun `atomic replace with missing temp leaves target intact`() {
        val target = tmp.newFile("package.json").apply { writeText("old") }
        assertFalse(AtomicFiles.replace(File(tmp.root, "nope.tmp"), target))
        assertEquals("old", target.readText())
    }

    // ---- patch format -------------------------------------------------

    @Test
    fun `encode apply roundtrip leaves base untouched`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val patch =
            tmp.newFile("patch.gvdelta").apply {
                writeBytes(DeltaPatchFormat.encode(baseBytes, targetBytes))
            }
        val out = File(tmp.root, "out.bin")
        val header = DeltaPatchFormat.apply(base, patch, out)
        assertArrayEquals(targetBytes, out.readBytes())
        assertArrayEquals(baseBytes, base.readBytes())
        assertEquals(Sha256.hex(baseBytes), header.baseSha256)
        assertEquals(Sha256.hex(targetBytes), header.targetSha256)
        assertEquals(targetBytes.size.toLong(), header.targetSize)
    }

    @Test
    fun `apply refuses to patch in place`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val patch =
            tmp.newFile("patch.gvdelta").apply {
                writeBytes(DeltaPatchFormat.encode(baseBytes, targetBytes))
            }
        try {
            DeltaPatchFormat.apply(base, patch, base)
            fail("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // expected
        }
        assertArrayEquals(baseBytes, base.readBytes())
    }

    @Test
    fun `corrupt patch fails deletes output and preserves base`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val patchBytes = DeltaPatchFormat.encode(baseBytes, targetBytes)
        // Flip a byte inside the INSERT payload (just before the
        // suffix COPY + END): output hash must then mismatch.
        val corrupted = patchBytes.copyOf()
        // Header + COPY-prefix op (17) + INSERT op/length (9) puts
        // the INSERT payload at HEADER_SIZE + 26; flip inside it.
        corrupted[DeltaPatchFormat.HEADER_SIZE + 30] =
            (corrupted[DeltaPatchFormat.HEADER_SIZE + 30].toInt() xor 0xFF).toByte()
        val patch = tmp.newFile("patch.gvdelta").apply { writeBytes(corrupted) }
        val out = File(tmp.root, "out.bin")
        try {
            DeltaPatchFormat.apply(base, patch, out)
            fail("expected DeltaPatchException")
        } catch (e: DeltaPatchException) {
            // expected
        }
        assertFalse(out.exists())
        assertArrayEquals(baseBytes, base.readBytes())
    }

    @Test
    fun `truncated and unknown-op patches fail`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val patchBytes = DeltaPatchFormat.encode(baseBytes, targetBytes)

        val truncated =
            tmp.newFile("truncated.gvdelta").apply {
                writeBytes(patchBytes.copyOf(patchBytes.size - 5))
            }
        try {
            DeltaPatchFormat.apply(base, truncated, File(tmp.root, "o1.bin"))
            fail("expected DeltaPatchException")
        } catch (e: DeltaPatchException) {
            // expected
        }

        val badOp = patchBytes.copyOf()
        badOp[DeltaPatchFormat.HEADER_SIZE] = 0x7F
        val unknown = tmp.newFile("unknown.gvdelta").apply { writeBytes(badOp) }
        try {
            DeltaPatchFormat.apply(base, unknown, File(tmp.root, "o2.bin"))
            fail("expected DeltaPatchException")
        } catch (e: DeltaPatchException) {
            // expected
        }
        assertArrayEquals(baseBytes, base.readBytes())
    }

    @Test
    fun `empty target and identical base-target roundtrip`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val emptyPatch =
            tmp.newFile("empty.gvdelta").apply {
                writeBytes(DeltaPatchFormat.encode(baseBytes, ByteArray(0)))
            }
        val emptyOut = File(tmp.root, "empty.bin")
        DeltaPatchFormat.apply(base, emptyPatch, emptyOut)
        assertEquals(0L, emptyOut.length())

        val samePatch =
            tmp.newFile("same.gvdelta").apply {
                writeBytes(DeltaPatchFormat.encode(baseBytes, baseBytes))
            }
        val sameOut = File(tmp.root, "same.bin")
        DeltaPatchFormat.apply(base, samePatch, sameOut)
        assertArrayEquals(baseBytes, sameOut.readBytes())
    }

    // ---- DeltaPatcher orchestration -----------------------------------

    @Test
    fun `delta update replaces installed package atomically`() {
        val target = tmp.newFile("package.json").apply { writeBytes(baseBytes) }
        val patch = DeltaPatchFormat.encode(baseBytes, targetBytes)
        val downloader = FakeDownloader(patch)
        var fallbackCalls = 0
        val result =
            DeltaPatcher(downloader).update(
                manifest = manifest(patch),
                baseFile = target,
                targetFile = target,
                fallback =
                    FullDownloadFallback {
                        fallbackCalls++
                        true
                    },
            )
        assertTrue(result is DeltaResult.Success)
        result as DeltaResult.Success
        assertTrue(result.usedDelta)
        assertEquals("2.0.0", result.targetVersion)
        assertArrayEquals(targetBytes, target.readBytes())
        assertEquals(0, fallbackCalls)
        assertFalse(File(tmp.root, "package.json.delta.part").exists())
    }

    @Test
    fun `delta download resumes existing part file`() {
        val target = tmp.newFile("package.json").apply { writeBytes(baseBytes) }
        val patch = DeltaPatchFormat.encode(baseBytes, targetBytes)
        val part = File(tmp.root, "package.json.delta.part")
        part.writeBytes(patch.copyOf(patch.size / 2))
        val downloader = FakeDownloader(patch)
        val result =
            DeltaPatcher(downloader).update(
                manifest = manifest(patch),
                baseFile = target,
                targetFile = target,
            )
        assertTrue(result is DeltaResult.Success)
        assertEquals((patch.size / 2).toLong(), downloader.resumedFrom)
        assertArrayEquals(targetBytes, target.readBytes())
    }

    @Test
    fun `base mismatch falls back without downloading delta`() {
        val target = tmp.newFile("package.json").apply { writeBytes("other".toByteArray()) }
        val patch = DeltaPatchFormat.encode(baseBytes, targetBytes)
        val downloader = FakeDownloader(patch)
        val result =
            DeltaPatcher(downloader).update(
                manifest = manifest(patch),
                baseFile = target,
                targetFile = target,
                fallback =
                    FullDownloadFallback {
                        target.writeBytes(targetBytes)
                        true
                    },
            )
        assertTrue(result is DeltaResult.Success)
        assertFalse((result as DeltaResult.Success).usedDelta)
        assertEquals(0, downloader.calls)
        assertArrayEquals(targetBytes, target.readBytes())
    }

    @Test
    fun `corrupt delta hash falls back and discards patch`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val target = File(tmp.root, "package.json")
        val patch = DeltaPatchFormat.encode(baseBytes, targetBytes)
        val corrupted = patch.copyOf()
        corrupted[corrupted.size - 2] =
            (corrupted[corrupted.size - 2].toInt() xor 0xFF).toByte()
        // Manifest hashes the GOOD patch; the wire delivered a bad one.
        val result =
            DeltaPatcher(FakeDownloader(corrupted)).update(
                manifest = manifest(patch),
                baseFile = base,
                targetFile = target,
                fallback =
                    FullDownloadFallback {
                        target.writeBytes(targetBytes)
                        true
                    },
            )
        assertTrue(result is DeltaResult.Success)
        assertFalse((result as DeltaResult.Success).usedDelta)
        assertArrayEquals(baseBytes, base.readBytes())
        assertArrayEquals(targetBytes, target.readBytes())
        assertFalse(File(tmp.root, "package.json.delta.part").exists())
    }

    @Test
    fun `patch header target mismatch falls back`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val target = File(tmp.root, "package.json")
        // Patch is internally consistent but produces other content
        // than fullSha256 promises (manifest built for targetBytes).
        val wrongTarget =
            ("GVPKG-common-prefix-" + "C".repeat(300) + "-common-suffix")
                .toByteArray()
        val patch = DeltaPatchFormat.encode(baseBytes, wrongTarget)
        val manifest =
            manifest(patch).copy(
                fullSha256 = Sha256.hex(targetBytes),
            )
        val result =
            DeltaPatcher(FakeDownloader(patch)).update(
                manifest = manifest,
                baseFile = base,
                targetFile = target,
                fallback =
                    FullDownloadFallback {
                        target.writeBytes(targetBytes)
                        true
                    },
            )
        assertTrue(result is DeltaResult.Success)
        assertFalse((result as DeltaResult.Success).usedDelta)
        assertArrayEquals(baseBytes, base.readBytes())
        assertArrayEquals(targetBytes, target.readBytes())
    }

    @Test
    fun `patch passing delta hash but applying corrupt falls back`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val target = File(tmp.root, "package.json")
        val patch = DeltaPatchFormat.encode(baseBytes, targetBytes)
        val corrupted = patch.copyOf()
        corrupted[DeltaPatchFormat.HEADER_SIZE + 30] =
            (corrupted[DeltaPatchFormat.HEADER_SIZE + 30].toInt() xor 0xFF).toByte()
        // deltaSha256 matches the corrupted patch (e.g. backend built
        // it wrong): only the post-apply full-hash check can catch it.
        val result =
            DeltaPatcher(FakeDownloader(corrupted)).update(
                manifest = manifest(corrupted),
                baseFile = base,
                targetFile = target,
                fallback =
                    FullDownloadFallback {
                        target.writeBytes(targetBytes)
                        true
                    },
            )
        assertTrue(result is DeltaResult.Success)
        assertFalse((result as DeltaResult.Success).usedDelta)
        assertArrayEquals(baseBytes, base.readBytes())
        assertArrayEquals(targetBytes, target.readBytes())
        assertFalse(File(tmp.root, "package.json.delta.part").exists())
    }

    @Test
    fun `download failure keeps part for resume and falls back`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val target = File(tmp.root, "package.json")
        val patch = DeltaPatchFormat.encode(baseBytes, targetBytes)
        val downloader =
            FakeDownloader(
                patch,
                outcome = DeltaDownloadOutcome.Failure("connection reset", httpStatus = 503),
                writeBytes = 40,
            )
        val result =
            DeltaPatcher(downloader).update(
                manifest = manifest(patch),
                baseFile = base,
                targetFile = target,
                fallback =
                    FullDownloadFallback {
                        target.writeBytes(targetBytes)
                        true
                    },
            )
        assertTrue(result is DeltaResult.Success)
        assertFalse((result as DeltaResult.Success).usedDelta)
        val part = File(tmp.root, "package.json.delta.part")
        assertTrue(part.isFile)
        assertEquals(40L, part.length())
        assertArrayEquals(baseBytes, base.readBytes())
    }

    @Test
    fun `no delta manifest uses fallback or fails cleanly`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val target = File(tmp.root, "package.json")

        val noFallback =
            DeltaPatcher(FakeDownloader(ByteArray(0))).update(
                manifest = null,
                baseFile = base,
                targetFile = target,
            )
        assertTrue(noFallback is DeltaResult.Failure)
        assertFalse((noFallback as DeltaResult.Failure).fallbackAttempted)
        assertArrayEquals(baseBytes, base.readBytes())

        val withFallback =
            DeltaPatcher(FakeDownloader(ByteArray(0))).update(
                manifest = null,
                baseFile = base,
                targetFile = target,
                fallback =
                    FullDownloadFallback {
                        target.writeBytes(targetBytes)
                        true
                    },
            )
        assertTrue(withFallback is DeltaResult.Success)
        assertFalse((withFallback as DeltaResult.Success).usedDelta)
    }

    @Test
    fun `delta not smaller than full package is skipped`() {
        val target = tmp.newFile("package.json").apply { writeBytes(baseBytes) }
        val patch = DeltaPatchFormat.encode(baseBytes, targetBytes)
        val downloader = FakeDownloader(patch)
        val result =
            DeltaPatcher(downloader).update(
                manifest = manifest(patch, fullSize = patch.size.toLong()),
                baseFile = target,
                targetFile = target,
                fallback =
                    FullDownloadFallback {
                        target.writeBytes(targetBytes)
                        true
                    },
            )
        assertTrue(result is DeltaResult.Success)
        assertFalse((result as DeltaResult.Success).usedDelta)
        assertEquals(0, downloader.calls)
    }

    @Test
    fun `cancelled delta does not fall back`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val target = File(tmp.root, "package.json")
        val patch = DeltaPatchFormat.encode(baseBytes, targetBytes)
        var fallbackCalls = 0
        val result =
            DeltaPatcher(
                FakeDownloader(patch, outcome = DeltaDownloadOutcome.Cancelled),
            ).update(
                manifest = manifest(patch),
                baseFile = base,
                targetFile = target,
                fallback =
                    FullDownloadFallback {
                        fallbackCalls++
                        true
                    },
            )
        assertTrue(result is DeltaResult.Cancelled)
        assertEquals(0, fallbackCalls)
        assertArrayEquals(baseBytes, base.readBytes())
    }

    @Test
    fun `fallback failure is reported with base preserved`() {
        val base = tmp.newFile("base.bin").apply { writeBytes(baseBytes) }
        val target = File(tmp.root, "package.json")
        val result =
            DeltaPatcher(FakeDownloader(ByteArray(0))).update(
                manifest = null,
                baseFile = base,
                targetFile = target,
                fallback = FullDownloadFallback { false },
            )
        assertTrue(result is DeltaResult.Failure)
        assertTrue((result as DeltaResult.Failure).fallbackAttempted)
        assertArrayEquals(baseBytes, base.readBytes())
        assertFalse(target.exists())
    }
}
