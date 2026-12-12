package io.composecast.server.admin

import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** ADR 0046: HTMX and CodeMirror are served by the panel, with the bytes the templates' SRI hashes name. */
class AdminVendorAssetsTest {
    private val templates = File("src/main/resources/templates/admin")

    /** Every `src`/`href` under `/admin/assets/vendor/` in the templates, with its `integrity` hash. */
    private fun vendoredReferences(): Map<String, String> {
        val cmBase = Regex("""<#assign cm = "([^"]+)">""")
        val ref = Regex("""(?:src|href)="([^"]+)" integrity="(sha384-[^"]+)"""")
        return templates.walk().filter { it.extension == "ftl" }.flatMap { file ->
            val text = file.readText()
            val cm = cmBase.find(text)?.groupValues?.get(1).orEmpty()
            ref.findAll(text).map { it.groupValues[1].replace("\${cm}", cm) to it.groupValues[2] }
        }.filter { it.first.startsWith("/admin/assets/vendor/") }.toMap()
    }

    @Test
    fun `vendored assets are served with the bytes their integrity hashes name`() {
        val refs = vendoredReferences()
        assertTrue(refs.keys.any { "htmx" in it }, "HTMX is referenced: $refs")
        assertTrue(refs.keys.count { "codemirror" in it } >= 10, "CodeMirror files are referenced: $refs")
        AdminTestHost().run { client ->
            refs.forEach { (path, integrity) ->
                val res = client.get(path)
                assertEquals(HttpStatusCode.OK, res.status, path)
                val sha = MessageDigest.getInstance("SHA-384").digest(res.readRawBytes())
                assertEquals(integrity, "sha384-" + Base64.getEncoder().encodeToString(sha), path)
                assertEquals("public, max-age=31536000, immutable", res.headers[HttpHeaders.CacheControl], path)
            }
            assertEquals(HttpStatusCode.NotFound, client.get("/admin/assets/vendor/nope.js").status)
        }
    }

    @Test
    fun `admin pages name no CDN, in the CSP or the templates`() {
        AdminTestHost().run { client ->
            val csp = assertNotNull(client.get("/admin/login").headers["Content-Security-Policy"])
            assertFalse("unpkg" in csp || "jsdelivr" in csp, csp)
        }
        templates.walk().filter { it.isFile }.forEach { file ->
            val text = file.readText()
            assertFalse("unpkg.com" in text || "jsdelivr" in text, "${file.name} loads from a CDN")
        }
    }
}
