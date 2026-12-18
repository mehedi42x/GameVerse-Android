package com.gameverse.app.data.download

import java.math.BigInteger
import java.security.MessageDigest

/**
 * Pure-Kotlin RFC 8032 Ed25519 verification fallback.
 *
 * Android's JCA "Ed25519" KeyFactory/Signature only exists on API 33+
 * and is missing on some providers/images (e.g. the API 33 x86_64
 * google_apis emulator throws NoSuchAlgorithmException), while minSdk
 * is 24. Without this fallback every signed package is refused on
 * those devices. Verification only (no signing, no secret material),
 * run once per download, so simple affine arithmetic is fast enough.
 * Fail-closed: any malformed input returns false.
 */
object Ed25519Verify {
    private val P: BigInteger =
        BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val L: BigInteger =
        BigInteger.ONE.shiftLeft(252)
            .add(BigInteger("27742317777372353535851937790883648493"))
    private val D: BigInteger =
        BigInteger(
            "37095705934669439343138083508754565189542113879843219016388785533085940283555",
        )
    private val I: BigInteger =
        BigInteger(
            "19681161376707505956807079304988542015446066515923890162744021073123829784752",
        )
    private val BX =
        BigInteger(
            "15112221349535400772501151409588531511454012693041857206046113283949847762202",
        )
    private val BY =
        BigInteger(
            "46316835694926478169428394003475163141307993866256225615783033603165251855960",
        )

    private data class Point(val x: BigInteger, val y: BigInteger)

    private fun mod(a: BigInteger): BigInteger = a.mod(P)

    private fun add(
        p: Point,
        q: Point
    ): Point {
        val t = mod(D.multiply(p.x).multiply(q.x).multiply(p.y).multiply(q.y))
        val x =
            mod(
                p.x.multiply(q.y).add(q.x.multiply(p.y))
                    .multiply(BigInteger.ONE.add(t).modInverse(P)),
            )
        val y =
            mod(
                p.y.multiply(q.y).add(p.x.multiply(q.x))
                    .multiply(BigInteger.ONE.subtract(t).modInverse(P)),
            )
        return Point(x, y)
    }

    private fun mul(
        p: Point,
        e: BigInteger
    ): Point {
        var result = Point(BigInteger.ZERO, BigInteger.ONE)
        var addend = p
        var k = e
        while (k.signum() > 0) {
            if (k.testBit(0)) result = add(result, addend)
            addend = add(addend, addend)
            k = k.shiftRight(1)
        }
        return result
    }

    /** Little-endian bytes -> integer; top bit of last byte is the x sign. */
    private fun decodeInt(bytes: ByteArray): BigInteger {
        var v = BigInteger.ZERO
        for (i in bytes.indices.reversed()) {
            v = v.shiftLeft(8).or(BigInteger.valueOf((bytes[i].toInt() and 0xff).toLong()))
        }
        return v
    }

    private fun decodePoint(bytes: ByteArray): Point? {
        if (bytes.size != 32) return null
        val signX = (bytes[31].toInt() and 0x80) != 0
        val masked = bytes.copyOf()
        masked[31] = (masked[31].toInt() and 0x7f).toByte()
        val y = decodeInt(masked)
        if (y >= P) return null
        // x^2 = (y^2 - 1) / (d*y^2 + 1)
        val y2 = mod(y.multiply(y))
        val xx =
            mod(
                y2.subtract(BigInteger.ONE)
                    .multiply(mod(D.multiply(y2).add(BigInteger.ONE)).modInverse(P)),
            )
        var x = xx.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P)
        if (mod(x.multiply(x)) != xx) x = mod(x.multiply(I))
        if (mod(x.multiply(x)) != xx) return null
        if (x.signum() == 0 && signX) return null
        if (x.testBit(0) != signX) x = P.subtract(x)
        return Point(x, y)
    }

    // detekt: Guard-clause cryptographic validation.
    @Suppress("ReturnCount")
    fun verify(
        publicKey: ByteArray,
        message: ByteArray,
        signature: ByteArray
    ): Boolean {
        return try {
            if (publicKey.size != 32 || signature.size != 64) return false
            val a = decodePoint(publicKey) ?: return false
            val rBytes = signature.copyOfRange(0, 32)
            val r = decodePoint(rBytes) ?: return false
            val s = decodeInt(signature.copyOfRange(32, 64))
            if (s >= L) return false
            val h =
                MessageDigest.getInstance("SHA-512").apply {
                    update(rBytes)
                    update(publicKey)
                    update(message)
                }.digest()
            val k = decodeInt(h)
            val left = mul(Point(BX, BY), s)
            val right = add(r, mul(a, k))
            left.x == right.x && left.y == right.y
        } catch (e: Exception) {
            false
        }
    }
}
