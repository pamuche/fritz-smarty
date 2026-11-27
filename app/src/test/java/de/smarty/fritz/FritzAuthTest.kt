package de.smarty.fritz

import de.smarty.fritz.data.fritz.FritzAuth
import org.junit.Assert.assertEquals
import org.junit.Test

class FritzAuthTest {
    @Test fun pbkdf2MatchesReference() {
        val out = FritzAuth.pbkdf2Sha256("pw".toByteArray(), byteArrayOf(0xa1.toByte(), 0xb2.toByte()), 10)
        assertEquals("fcaa99363bbef34846d3f39ddc4b5e7b8d0189a48f5fe16a9241cd9851288dee", out.joinToString("") { "%02x".format(it) })
    }

    /** Example from AVM's "Session-ID" technical note. */
    @Test fun md5Example() {
        assertEquals("1234567z-9e224a41eeefa284df7bb0f26c2913e2", FritzAuth.response("1234567z", "äbc"))
    }
}
