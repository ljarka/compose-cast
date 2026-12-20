package io.composecast.authoring

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** A tap in a turn's A2UI controls, by the event names `ChatA2ui` on the server sends (`docs/mobile-api.md`). */
internal sealed interface ChatEvent {
    data class Suggest(val text: String) : ChatEvent

    data class Answer(val text: String) : ChatEvent

    data object Undo : ChatEvent

    data object Publish : ChatEvent

    /** T-080: Remember ([approve]) or Dismiss the lesson the AI learnt by fixing its mistake. */
    data class Lesson(val id: Int, val approve: Boolean) : ChatEvent

    companion object {
        /** Null for an event this app does not know (a newer server) or an empty answer: ignored. */
        fun of(name: String, context: Map<String, Any?>): ChatEvent? = when (name) {
            "suggest" -> (context["text"] as? String)?.takeIf { it.isNotBlank() }?.let(::Suggest)
            "answer" -> formatAnswers(context)?.let(::Answer)
            "undo" -> Undo
            "publish" -> Publish
            "lesson_approve", "lesson_dismiss" ->
                (context["lessonId"] as? String)?.toIntOrNull()?.let { Lesson(it, approve = name == "lesson_approve") }
            else -> null
        }

        private fun formatAnswers(context: Map<String, Any?>): String? = context.entries.mapNotNull { (label, raw) ->
            val value = when (raw) {
                is List<*> -> raw.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }.joinToString(", ")
                is String -> raw.trim()
                else -> ""
            }
            if (label.isBlank() || value.isEmpty()) null else "$label: $value"
        }.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }
}

/** A user message currently in flight: shown in the transcript while the AI works, cleared on response. */
internal data class PendingMessage(val text: String, val image: ChatImage? = null)

/** Remembers the sign-in of a server (the app: [TokenStore]; tests: a map). */
internal interface SessionStore {
    fun get(serverUrl: String): Session?

    fun put(serverUrl: String, session: Session)

    fun clear(serverUrl: String)
}

/**
 * The authoring chat's state and actions for one server (T-079), without Android views: login,
 * screen list, one screen's conversation. Compose reads the `by mutableStateOf` fields; [scope]
 * runs the calls. A 401 `unauthorized` (expired or revoked token) goes back to the login form.
 */
internal class AuthoringController(
    val serverUrl: String,
    private val api: AuthoringApi,
    private val sessions: SessionStore,
    private val scope: CoroutineScope,
) {
    var session by mutableStateOf(sessions.get(serverUrl).also { api.token = it?.token })
        private set
    var screens by mutableStateOf<List<ScreenEntry>?>(null)
        private set

    /** T-092: whether the signed-in account can edit the active app (false = read-only viewer). */
    var canEditApp by mutableStateOf(true)
        private set

    /** T-092: display name of the active app (from the server, when multi-app). */
    var appName by mutableStateOf<String?>(null)
        private set

    var chat by mutableStateOf<ChatState?>(null)
        private set

    /** The brand colors screen is open; [brand] is its state once loaded. */
    var brandOpen by mutableStateOf(false)
        private set
    var brand by mutableStateOf<BrandState?>(null)
        private set

    /** A short confirmation for a snackbar (e.g. saved colors); cleared when shown. */
    var notice by mutableStateOf<String?>(null)
        private set

    /** A call is running (spinner, buttons disabled). */
    var busy by mutableStateOf(false)
        private set

    /** The last failure, for a message; cleared by the next action. */
    var error by mutableStateOf<String?>(null)
        private set

    /** The text of a message the server did not take (failure): kept for the input field. */
    var unsent by mutableStateOf<String?>(null)
        private set

    /** T-083: the inspiration image the next message sends; kept when the server did not take it. */
    var attachment by mutableStateOf<ChatImage?>(null)
        private set

    /** The message currently being sent: shown in the transcript immediately, cleared on response. */
    var pending by mutableStateOf<PendingMessage?>(null)
        private set

    fun attach(image: ChatImage?) {
        if (busy) return
        attachment = image
    }

    /** A failure outside a call (e.g. the picked image could not be read), for the message. */
    fun showError(message: String) {
        error = message
    }

    fun login(email: String, password: String) = run {
        val result = api.login(email.trim(), password)
        session = Session(result.token, result.email).also { sessions.put(serverUrl, it) }
        val response = api.screensResponse()
        screens = response.screens
        canEditApp = response.canEdit
        appName = response.appName
    }

    fun logout() = run {
        api.logout()
        signedOut()
    }

    fun loadScreens() = run {
        val response = api.screensResponse()
        screens = response.screens
        canEditApp = response.canEdit
        appName = response.appName
    }

    fun setHome(screenId: String) = run { screens = api.setHome(screenId) }

    fun deleteScreen(screenId: String) = run { screens = api.deleteScreen(screenId) }

    fun createScreen(id: String, title: String) = run {
        val created = api.createScreen(id.trim(), title.trim())
        screens = api.screensResponse().screens
        chat = api.chat(created.id)
    }

    fun open(screenId: String) = run { chat = api.chat(screenId) }

    fun openBrand(open: Boolean = true) {
        brandOpen = open
        if (open) {
            run { brand = api.brand() }
        } else {
            brand = null
            error = null
        }
    }

    fun saveBrand(colors: BrandColors) = run {
        brand = api.saveBrand(colors)
        notice = "Saved. Apps get the new colors with their next screen."
    }

    fun dismiss(error: Boolean = false, notice: Boolean = false) {
        if (error) this.error = null
        if (notice) this.notice = null
    }

    fun closeChat() {
        chat = null
        attachment = null
        pending = null
        documents.clear()
        images.clear()
        error = null
        loadScreens()
    }

    /** Sends [message] with the [attachment], if any (then the text may be empty). */
    fun send(message: String) {
        if (busy) return
        val screen = chat?.screenId ?: return
        val image = attachment
        val trimmed = message.trim()
        if (trimmed.isEmpty() && image == null) return
        unsent = null
        attachment = null
        pending = PendingMessage(trimmed, image)
        run(
            onFailure = {
                unsent = message
                if (image != null && attachment == null) attachment = image
            },
        ) {
            try {
                val updated = api.send(screen, trimmed, image)
                if (image != null) {
                    updated.turns.lastOrNull { it.role == "user" && it.hasImage }?.let { turn ->
                        images[screen to turn.id] = image.bytes
                    }
                }
                chat = updated
            } finally {
                pending = null
            }
        }
    }

    fun onEvent(event: ChatEvent) {
        val screen = chat?.screenId ?: return
        when (event) {
            is ChatEvent.Suggest -> send(event.text)
            is ChatEvent.Answer -> send(event.text)
            ChatEvent.Undo -> run { chat = api.undo(screen) }
            ChatEvent.Publish -> run { chat = api.publish(screen) }
            is ChatEvent.Lesson -> run { chat = api.lesson(screen, event.id, event.approve) }
        }
    }

    /** Turn documents already fetched (a turn's screen never changes): scrolling back costs nothing. */
    private val documents = mutableMapOf<Pair<String, Int>, ByteArray>()

    /** The RC document of [turnId]'s screen; null (and [error]) when it cannot be loaded. */
    suspend fun document(screenId: String, turnId: Int): ByteArray? {
        documents[screenId to turnId]?.let { return it }
        return try {
            api.document(screenId, turnId).also { documents[screenId to turnId] = it }
        } catch (e: AuthoringException) {
            if (e.signedOut) signedOut()
            error = e.message
            null
        }
    }

    /** Inspiration images already fetched (T-083); a sent image never changes. */
    private val images = mutableMapOf<Pair<String, Int>, ByteArray>()

    /** The image sent with [turnId]; null when it cannot be loaded (no snackbar: the bubble says so). */
    suspend fun image(screenId: String, turnId: Int): ByteArray? {
        images[screenId to turnId]?.let { return it }
        return try {
            api.image(screenId, turnId).also { images[screenId to turnId] = it }
        } catch (e: AuthoringException) {
            if (e.signedOut) signedOut()
            null
        }
    }

    private fun signedOut() {
        sessions.clear(serverUrl)
        documents.clear()
        images.clear()
        attachment = null
        pending = null
        api.token = null
        session = null
        screens = null
        chat = null
        brandOpen = false
        brand = null
    }

    private fun run(onFailure: () -> Unit = {}, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: AuthoringException) {
                onFailure()
                if (e.signedOut) signedOut()
                error = e.message
            } finally {
                busy = false
            }
        }
    }
}
