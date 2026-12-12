package com.droidrig.core.auth

import com.droidrig.core.model.AppDispatchers
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceUtilsTest {

    @Test
    fun `loopback server keeps redirectUri stable after close`() {
        val dispatchers = object : AppDispatchers {
            override val main = Dispatchers.Unconfined
            override val io = Dispatchers.IO
            override val default = Dispatchers.Default
        }
        val server = LoopbackCallbackServer("/oauth2callback", dispatchers)
        val beforeClose = server.redirectUri
        val portBefore = server.port
        assertTrue(portBefore > 0)
        server.close()
        assertEquals(beforeClose, server.redirectUri)
        assertEquals(portBefore, server.port)
    }

    @Test
    fun `generates RFC 7636 compliant S256 challenge`() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val challenge = PkceUtils.generateS256Challenge(verifier)
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", challenge)
    }

    @Test
    fun `random tokens are unique and url safe`() {
        val a = PkceUtils.generateRandomToken(32)
        val b = PkceUtils.generateRandomToken(32)
        assertNotEquals(a, b)
        assertTrue(a.matches(Regex("^[A-Za-z0-9_-]+$")))
    }

    @Test
    fun `parses oauth callback query parameters`() {
        val params = PkceUtils.parseQueryParams("code=abc%2F123&state=xyz&client_id=cid_99")
        assertEquals("abc/123", params["code"])
        assertEquals("xyz", params["state"])
        assertEquals("cid_99", params["client_id"])
    }
}
