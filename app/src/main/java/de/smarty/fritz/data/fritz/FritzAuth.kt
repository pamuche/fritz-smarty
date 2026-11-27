package de.smarty.fritz.data.fritz

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Challenge-response for /login_sid.lua (PBKDF2 "version 2", FRITZ!OS ≥ 7.24; MD5 fallback). */
object FritzAuth {
    fun response(challenge: String, password: String): String =
        if (challenge.startsWith("2$")) pbkdf2Response(challenge, password) else md5Response(challenge, password)

    private fun pbkdf2Response(challenge: String, password: String): String {
        val parts = challenge.split('$')
        require(parts.size == 5) { "Malformed PBKDF2 challenge" }
        val iter1 = parts[1].toInt(); val salt1 = parts[2].hexToBytes()
        val iter2 = parts[3].toInt(); val salt2 = parts[4].hexToBytes()
        val hash1 = pbkdf2Sha256(password.toByteArray(Charsets.UTF_8), salt1, iter1)
        val hash2 = pbkdf2Sha256(hash1, salt2, iter2)
        return "${parts[4]}$${hash2.toHex()}"
    }

    private fun md5Response(challenge: String, password: String): String {
        // AVM: replace chars > 255 with '.', encode UTF-16LE.
        val safe = password.map { if (it.code > 255) '.' else it }.joinToString("")
        val digest = MessageDigest.getInstance("MD5")
            .digest("$challenge-$safe".toByteArray(Charsets.UTF_16LE))
        return "$challenge-${digest.toHex()}"
    }

    /** Single-block PBKDF2-HMAC-SHA256 (dkLen = 32) over raw byte passwords. */
    internal fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password, "HmacSHA256")) }
        var u = mac.doFinal(salt + byteArrayOf(0, 0, 0, 1))
        val out = u.copyOf()
        repeat(iterations - 1) {
            u = mac.doFinal(u)
            for (i in out.indices) out[i] = (out[i].toInt() xor u[i].toInt()).toByte()
        }
        return out
    }

    private fun String.hexToBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
