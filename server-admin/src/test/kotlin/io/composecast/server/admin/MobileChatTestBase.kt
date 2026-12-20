package io.composecast.server.admin

import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Shared setup of the phone chat tests: a fake AI with queued [replies], sign-in, calls. */
internal abstract class MobileChatTestBase {
    protected val host = AdminTestHost()
    protected val api = AdminPanelTest.MOBILE_API
    protected val replies = ArrayDeque<String>()
    protected val sentToModel = mutableListOf<String>()
    protected val ai = ComponentAiClient(
        AiHttpTransport { _, _, body ->
            sentToModel += body
            200 to
                buildJsonObject { put("message", buildJsonObject { put("content", replies.removeFirst()) }) }.toString()
        },
    )

    protected fun configureAi() {
        host.serverSettings[AppKeys.AI_PROVIDER] = "ollama"
        host.serverSettings[AppKeys.AI_BASE_URL] = "http://ai.example.com"
        host.serverSettings[AppKeys.AI_MODEL] = "test-model"
    }

    protected fun json(response: String) = Json.parseToJsonElement(response).jsonObject

    protected suspend fun HttpClient.signIn(email: String = "editor@example.com"): String {
        val user = host.auth.createUser(email, host.password, Role.EDITOR)
        host.apps.setMember(io.composecast.server.store.AppSlug.DEFAULT, user.id, Role.EDITOR.id)
        val response = post("$api/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"$email","password":"${host.password}"}""")
        }
        return json(response.bodyAsText())["token"]!!.jsonPrimitive.content
    }

    protected suspend fun HttpClient.call(
        method: HttpMethod,
        path: String,
        token: String,
        body: String? = null,
    ): HttpResponse = request("$api$path") {
        this.method = method
        header(HttpHeaders.Authorization, "Bearer $token")
        body?.let {
            contentType(ContentType.Application.Json)
            setBody(it)
        }
    }

    protected suspend fun HttpClient.chat(token: String, message: String, screen: String = "events") = call(
        HttpMethod.Post,
        "/screens/$screen/chat",
        token,
        Json.encodeToString(ChatRequest.serializer(), ChatRequest(message)),
    )

    protected fun seedScreen(id: String = "events", title: String = "Events") =
        host.screens.saveDraft(id, ScreenJson.encode(ScreenDefinition(id = id, title = title)))

    protected fun events(messages: List<JsonObject>): List<Pair<String, Map<String, String>>> = messages
        .mapNotNull { it["updateComponents"]?.jsonObject?.get("components")?.jsonArray }
        .flatten()
        .map { it.jsonObject }
        .filter { it["component"]!!.jsonPrimitive.content == "Button" }
        .map { button ->
            val event = button["action"]!!.jsonObject["event"]!!.jsonObject
            event["name"]!!.jsonPrimitive.content to
                (event["context"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content } ?: emptyMap())
        }
}
