package com.droidrig.app.antigravity

import com.droidrig.core.agent.acp.AcpFailure
import com.droidrig.core.agent.acp.AcpIssue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentSignInTest {
    private val welcome = "http://127.0.0.1:34210/onboarding?acpOnboarding=1"
    private val google = "https://accounts.google.com/o/oauth2/auth?state=first"

    @Test fun verificationOpensInBrowserWithoutChangingTheOneTimeLink() {
        val link = "https://accounts.google.com/v3/signin/continue?flow=a%2Bb&next=one%26two"
        assertEquals(link, AgentSignIn.externalLink(link))
        assertEquals(google, AgentSignIn.next(AgentSignIn.next(null, welcome), google).authorization.toString())
        val faq = "https://antigravity.google/docs/faq"
        assertEquals(faq, AgentSignIn.externalLink(faq))
        listOf(welcome, "javascript:alert(1)", "intent://accounts.google.com/", "not a url",
            link.replace("https:", "http:"), link.replace(".com", ".com.example.org"),
            link.replace(".com", ".com@example.org"), link.replace(".com", ".com:1234"),
            link.replace("accounts", "name@accounts")).forEach { assertNull(AgentSignIn.externalLink(it)) }
    }

    @Test fun opensGoogleAfterWelcomeAndHandlesRetries() {
        val start = AgentSignIn.next(null, welcome)
        assertNull(start.authorization)
        val request = AgentSignIn.next(start, google)
        assertEquals(google, request.authorization.toString())
        assertFalse(request.toString().contains("state="))
        val consumed = request.browserOpened()
        assertNull(consumed.authorization)
        val retry = AgentSignIn.next(consumed, google + "2")
        assertEquals(welcome, retry.onboarding.toString())
        assertEquals(google + "2", retry.authorization.toString())
    }

    @Test fun rejectsUnexpectedOriginsAndOutOfOrderRequests() {
        val start = AgentSignIn.next(null, welcome)
        listOf(google, welcome.replace("127.0.0.1", "example.com"), welcome.replace("34210", "80"),
            welcome.replace("onboarding", "other"), "not a url").forEach {
            assertEquals(AcpIssue.SIGN_IN, assertThrows(AcpFailure::class.java) { AgentSignIn.next(null, it) }.issue)
        }
        listOf(welcome, google.replace("https:", "http:"), google.replace(".com", ".com.evil.test"),
            google.replace(".com", ".com@evil.test"), google.replace("accounts", "user@accounts"),
            google.replace("/auth?", "/other?"), google + "#fragment").forEach {
            assertEquals(AcpIssue.SIGN_IN, assertThrows(AcpFailure::class.java) { AgentSignIn.next(start, it) }.issue)
        }
    }
}
