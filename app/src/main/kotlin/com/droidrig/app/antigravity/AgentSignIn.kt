package com.droidrig.app.antigravity

import com.droidrig.core.agent.acp.AcpFailure
import com.droidrig.core.agent.acp.AcpIssue
import java.net.URI
import java.net.URISyntaxException

/** Transient browser handoff. Never include the URLs in state dumps or saved state. */
class AgentSignIn private constructor(val onboarding: URI, val authorization: URI?) {
    fun browserOpened() = AgentSignIn(onboarding, null)

    companion object {
        // Verification URLs are issued per account. Only forward Google's HTTPS
        // destinations to the browser, never a redirect supplied by another host.
        internal fun externalLink(link: String): String? {
            val url = try {
                URI(link)
            } catch (_: URISyntaxException) {
                return null
            }
            if (url.scheme != "https" || url.rawUserInfo != null || url.port != -1) return null
            return when (url.rawAuthority) {
                "accounts.google.com", "myaccount.google.com", "support.google.com" -> url.toASCIIString()
                "antigravity.google" -> url.toASCIIString().takeIf { url.rawPath.startsWith("/docs/") }
                else -> null
            }
        }

        fun next(previous: AgentSignIn?, link: String): AgentSignIn {
            val url = try {
                URI(link)
            } catch (_: URISyntaxException) {
                throw AcpFailure(AcpIssue.SIGN_IN)
            }
            if (url.rawUserInfo != null || url.rawFragment != null || url.rawQuery.isNullOrBlank()) {
                throw AcpFailure(AcpIssue.SIGN_IN)
            }
            return when {
                previous == null && url.scheme == "http" && url.host == "127.0.0.1" &&
                    url.port in 1024..65535 && url.rawPath == "/onboarding" -> AgentSignIn(url, null)
                previous != null && url.scheme == "https" && url.rawAuthority == "accounts.google.com" &&
                    url.rawPath == "/o/oauth2/auth" -> AgentSignIn(previous.onboarding, url)
                else -> throw AcpFailure(AcpIssue.SIGN_IN)
            }
        }
    }
}
