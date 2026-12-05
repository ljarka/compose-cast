package io.composecast.server.admin

import io.composecast.protocol.ComponentJson
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.parameters
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** T-057: the component designer — start a drawing, save designs as JSON, problems come back. */
class DesignerPagesTest {
    private val host = AdminTestHost()

    private suspend fun HttpClient.page(cookie: String, path: String) = get(path) { header(HttpHeaders.Cookie, cookie) }

    private suspend fun HttpClient.saveDesign(cookie: String, id: String, json: String) =
        post("/admin/components/$id/design") {
            header(HttpHeaders.Cookie, cookie)
            contentType(ContentType.Application.Json)
            setBody(json)
        }

    @Test
    fun `a component started as a drawing opens in the designer and saves designs`() =
        host.run(withComponents = true) { client ->
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            val created = client.submitForm(
                "/admin/components",
                parameters {
                    append("id", "card")
                    append("start", "design")
                },
            ) { header(HttpHeaders.Cookie, cookie) }
            assertEquals(HttpStatusCode.SeeOther, created.status)
            assertEquals("/admin/components/card/design", created.headers[HttpHeaders.Location])

            // The draft is an empty starter artboard, stored without a compiled body.
            val draft = assertNotNull(host.components.get("card")?.draftJson)
            assertFalse("\"body\"" in draft)
            val starter = ComponentJson.decode(draft, "t")
            assertTrue(starter.design!!.elements.isEmpty(), "new component starts with an empty artboard")
            // No size picked (API): the first preset, Full; no component-wide corners.
            assertEquals(360f, starter.design!!.width)
            assertEquals(120f, starter.design!!.height)
            assertEquals(1f, starter.design!!.fillWidth)
            assertEquals(0f, starter.design!!.cornerRadius)
            assertEquals("box", starter.body["type"]!!.jsonPrimitive.content) // compiled on decode

            val page = client.page(cookie, "/admin/components/card/design").bodyAsText()
            assertContains(page, "<script type=\"application/json\" id=\"definition\">")
            assertContains(page, "id=\"size-presets\"")
            assertContains(page, "data-preset-fill=\"0.5\"")
            assertContains(page, "src=\"/admin/components/designer.js\"")
            assertContains(page, "id=\"code-json\"") // the JSON under the artboard
            val script = client.page(cookie, "/admin/components/designer.js")
            assertEquals(ContentType.Application.JavaScript, script.contentType()?.withoutParameters())
            assertContains(script.bodyAsText(), "normalizePath")

            val design = """{"id":"card","rcVersion":"1.0.0-alpha23","design":{"width":172,"height":260,"fillWidth":0.5,"elements":[
            {"id":"bg","type":"rect","w":172,"h":260,"anchor":"stretch","fill":"#FF112233"},
            {"id":"go","type":"tap","x":10,"y":10,"w":60,"h":40,"action":"navigate:main"}]}}"""
            val saved = client.saveDesign(cookie, "card", design)
            assertEquals(HttpStatusCode.OK, saved.status)
            val answer = Json.parseToJsonElement(saved.bodyAsText()).jsonObject
            assertEquals("true", answer["saved"]!!.jsonPrimitive.content)
            // The compiled RC JSON comes back for the designer's "Remote Compose" tab.
            assertEquals("box", answer["body"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            val savedDesign = ComponentJson.decode(host.components.get("card")!!.draftJson!!, "t").design!!
            assertEquals(260f, savedDesign.height)
            assertEquals(0.5f, savedDesign.fillWidth)

            // Problems come back with their path; nothing is saved.
            val bad = design.replace("#FF112233", "blue").replace("navigate:main", "dance")
            val refused = client.saveDesign(cookie, "card", bad)
            assertEquals(HttpStatusCode.UnprocessableEntity, refused.status)
            val problems = Json.parseToJsonElement(refused.bodyAsText()).jsonObject["problems"]!!.jsonArray
                .map { it.jsonPrimitive.content }
            assertTrue(problems.any { it.startsWith("design.elements[0].fill:") }, "$problems")
            assertTrue(problems.any { it.startsWith("design.elements[1].action:") }, "$problems")
            assertEquals(260f, ComponentJson.decode(host.components.get("card")!!.draftJson!!, "t").design!!.height)

            // Another component's id cannot be written through this one's URL.
            assertEquals(
                HttpStatusCode.UnprocessableEntity,
                client.saveDesign(cookie, "card", design.replace("\"id\":\"card\"", "\"id\":\"other\"")).status,
            )
        }

    @Test
    fun `a viewer sees the designer read-only and cannot save`() = host.run(withComponents = true) { client ->
        val editor = with(host) { client.loginAs(Role.EDITOR) }
        client.submitForm(
            "/admin/components",
            parameters {
                append("id", "card")
                append("start", "design")
            },
        ) { header(HttpHeaders.Cookie, editor) }
        val viewer = with(host) { client.loginAs(Role.VIEWER) }
        assertContains(client.page(viewer, "/admin/components/card/design").bodyAsText(), "data-can-edit=\"false\"")
        val json = host.components.get("card")!!.draftJson!!
        assertEquals(HttpStatusCode.Forbidden, client.saveDesign(viewer, "card", json).status)
    }

    @Test
    fun `the JSON editor links a designed component to the designer`() = host.run(withComponents = true) { client ->
        val cookie = with(host) { client.loginAs(Role.EDITOR) }
        client.submitForm(
            "/admin/components",
            parameters {
                append("id", "card")
                append("start", "design")
            },
        ) { header(HttpHeaders.Cookie, cookie) }
        assertContains(client.page(cookie, "/admin/components/card").bodyAsText(), "Open in the designer")
        assertContains(client.page(cookie, "/admin/components").bodyAsText(), "href=\"/admin/components/card/design\"")
    }

    @Test
    fun `the Components list shows each component's image, only with a renderer`() {
        host.run(withComponents = true) { client ->
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            client.submitForm(
                "/admin/components",
                parameters {
                    append("id", "card")
                    append("start", "design")
                },
            ) { header(HttpHeaders.Cookie, cookie) }
            assertFalse("thumb.png" in client.page(cookie, "/admin/components").bodyAsText())
        }
        val phone = java.io.ByteArrayOutputStream().also {
            javax.imageio.ImageIO.write(
                java.awt.image.BufferedImage(1078, 2399, java.awt.image.BufferedImage.TYPE_INT_ARGB),
                "png",
                it,
            )
        }.toByteArray()
        val other = AdminTestHost()
        other.run(withComponents = true, phoneRenderer = { phone }) { client ->
            val cookie = with(other) { client.loginAs(Role.EDITOR) }
            client.submitForm(
                "/admin/components",
                parameters {
                    append("id", "card")
                    append("start", "design")
                },
            ) { header(HttpHeaders.Cookie, cookie) }
            assertContains(
                client.page(cookie, "/admin/components").bodyAsText(),
                "src=\"/admin/components/card/thumb.png\"",
            )
            val thumb = client.page(cookie, "/admin/components/card/thumb.png")
            assertEquals(ContentType.Image.PNG, thumb.contentType())
            assertEquals(COMPONENT_THUMB_WIDTH, javax.imageio.ImageIO.read(thumb.bodyAsBytes().inputStream()).width)
        }
    }

    @Test
    fun `a new component starts as a drawing, with no choice to make`() = host.run(withComponents = true) { client ->
        val cookie = with(host) { client.loginAs(Role.EDITOR) }
        assertFalse("Start with" in client.page(cookie, "/admin/components").bodyAsText())
        val created = client.submitForm("/admin/components", parameters { append("id", "plain") }) {
            header(HttpHeaders.Cookie, cookie)
        }
        assertEquals("/admin/components/plain/design", created.headers[HttpHeaders.Location])
        assertNotNull(ComponentJson.decode(host.components.get("plain")!!.draftJson!!, "t").design)
    }

    @Test
    fun `a new component starts on the canvas size picked in the form`() = host.run(withComponents = true) { client ->
        val cookie = with(host) { client.loginAs(Role.EDITOR) }
        suspend fun create(vararg fields: Pair<String, String>) = client.submitForm(
            "/admin/components",
            parameters { fields.forEach { (k, v) -> append(k, v) } },
        ) { header(HttpHeaders.Cookie, cookie) }
        fun design(id: String) = ComponentJson.decode(host.components.get(id)!!.draftJson!!, "t").design!!

        // The form lists the presets, Full picked.
        val list = client.page(cookie, "/admin/components").bodyAsText()
        assertContains(list, "name=\"size\" value=\"full\" checked")
        assertContains(list, "172×172 dp · 50% of the width")

        assertEquals(HttpStatusCode.SeeOther, create("id" to "sq", "size" to "square").status)
        assertEquals(Triple(172f, 172f, 0.5f), design("sq").let { Triple(it.width, it.height, it.fillWidth) })

        val custom = create("id" to "own", "size" to "custom", "width" to "300", "height" to "48", "fill" to "1")
        assertEquals(HttpStatusCode.SeeOther, custom.status)
        assertEquals(Triple(300f, 48f, 1f), design("own").let { Triple(it.width, it.height, it.fillWidth) })

        // Out of range: nothing created, the form comes back with what was typed.
        val bad = create("id" to "tiny", "size" to "custom", "width" to "10", "height" to "48", "fill" to "1")
        assertEquals(HttpStatusCode.UnprocessableEntity, bad.status)
        assertEquals(null, host.components.get("tiny"))
        val form = bad.bodyAsText()
        assertContains(form, "Pick a size")
        assertContains(form, "name=\"size\" value=\"custom\" checked")
        assertContains(form, "name=\"width\" type=\"number\" min=\"40\" max=\"2000\" value=\"10\"")
        assertEquals(HttpStatusCode.UnprocessableEntity, create("id" to "x", "size" to "huge").status)
    }
}
