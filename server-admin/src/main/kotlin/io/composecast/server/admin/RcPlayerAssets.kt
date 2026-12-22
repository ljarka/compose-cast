package io.composecast.server.admin

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration

/**
 * Same-origin caching proxy for the `dist/` files of `@yschimke/remote-compose-player-cmp`, the
 * Wasm player of the editor's interactive preview and of the public `/play` page (ADR 0066): no
 * third-party framing, and no 23 MB of Wasm in the server image. Every file is downloaded once.
 */
object RcPlayerAssets {
    /** 4.18.2 is the first version that decodes RC text input (op 60); older ones refuse the screen. */
    const val VERSION = "4.21.0"
    private const val UPSTREAM = "https://unpkg.com/@yschimke/remote-compose-player-cmp@$VERSION/dist/"
    private val PATH = Regex("[a-zA-Z0-9._/-]+")

    /** Where downloaded files are kept; `Main` points it into the data directory in admin mode. */
    @Volatile
    var cacheRoot: Path = Path.of(System.getProperty("java.io.tmpdir"))

    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    /** Answers with the player file at the route's `{path...}`; a leading version segment is ignored. */
    suspend fun respond(call: ApplicationCall) {
        val parts = call.parameters.getAll("path").orEmpty().let { if (it.firstOrNull() == VERSION) it.drop(1) else it }
        val rel = parts.joinToString("/")
        val bytes = if (rel.isEmpty() || !PATH.matches(rel) || ".." in parts || rel.startsWith("/")) null else load(rel)
        if (bytes == null) return call.respondBytes(ByteArray(0), ContentType.Text.Plain, HttpStatusCode.NotFound)
        call.respondBytes(if (rel == "index.html") injectDragToScroll(bytes) else bytes, rcPlayerContentType(rel))
    }

    private suspend fun load(rel: String): ByteArray? = withContext(Dispatchers.IO) {
        val dir = cacheRoot.resolve("composecast-rc-player-$VERSION")
        val cached = dir.resolve(rel).normalize()
        if (!cached.startsWith(dir)) return@withContext null
        if (Files.isRegularFile(cached)) return@withContext Files.readAllBytes(cached)
        val request = HttpRequest.newBuilder(URI.create(UPSTREAM + rel)).timeout(Duration.ofSeconds(60)).GET().build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofByteArray())
        if (response.statusCode() != 200) return@withContext null
        val data = response.body()
        Files.createDirectories(cached.parent)
        val tmp = cached.resolveSibling("${cached.fileName}.${System.nanoTime()}.tmp")
        Files.write(tmp, data)
        Files.move(tmp, cached, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        data
    }
}

/**
 * Injects a tiny drag-to-wheel bridge into `/admin/rc-player/index.html` so dragging with a mouse
 * scrolls the Compose Multiplatform Wasm canvas just like the static phone preview, without
 * interfering with normal clicks/taps.
 */
internal fun injectDragToScroll(htmlBytes: ByteArray): ByteArray {
    val html = htmlBytes.decodeToString()
    val marker = "</body>"
    val idx = html.lastIndexOf(marker, ignoreCase = true)
    val patched = if (idx >= 0) {
        html.substring(0, idx) + RC_PLAYER_DRAG_SCROLL_SCRIPT + html.substring(idx)
    } else {
        html + RC_PLAYER_DRAG_SCROLL_SCRIPT
    }
    return patched.toByteArray()
}

private fun rcPlayerContentType(path: String): ContentType = when (path.substringAfterLast('.', "").lowercase()) {
    "html" -> ContentType.Text.Html
    "js", "mjs" -> ContentType("text", "javascript")
    "wasm" -> ContentType("application", "wasm")
    "json" -> ContentType.Application.Json
    "css" -> ContentType.Text.CSS
    "ttf" -> ContentType("font", "ttf")
    "otf" -> ContentType("font", "otf")
    "woff2" -> ContentType("font", "woff2")
    else -> ContentType.Application.OctetStream
}

private val RC_PLAYER_DRAG_SCROLL_SCRIPT = """
<style>
  #rcPlayer { cursor: grab; }
  #rcPlayer.cc-dragging { cursor: grabbing; }
</style>
<script>
(function () {
  var down = false, dragging = false, startX = 0, startY = 0, lastX = 0, lastY = 0, suppressClick = false;
  var activeCanvas = null;
  function findCanvas(e) {
    if (e && typeof e.composedPath === "function") {
      var path = e.composedPath();
      for (var i = 0; i < path.length; i++) {
        if (path[i] && path[i].tagName === "CANVAS") return path[i];
      }
    }
    var root = document.getElementById("rcPlayer");
    if (root) {
      var direct = root.querySelector("canvas") || (root.shadowRoot && root.shadowRoot.querySelector("canvas"));
      if (direct) return direct;
      var nodes = root.querySelectorAll("*");
      for (var j = 0; j < nodes.length; j++) {
        if (nodes[j].shadowRoot) {
          var nested = nodes[j].shadowRoot.querySelector("canvas");
          if (nested) return nested;
        }
      }
    }
    return document.querySelector("canvas");
  }
  window.addEventListener("pointerdown", function (e) {
    if (e.pointerType !== "mouse" || e.button !== 0) return;
    var c = findCanvas(e);
    if (!c) return;
    activeCanvas = c;
    down = true;
    dragging = false;
    startX = lastX = e.clientX;
    startY = lastY = e.clientY;
  }, true);
  window.addEventListener("pointermove", function (e) {
    if (!down || !activeCanvas) return;
    var dx = e.clientX - lastX;
    var dy = e.clientY - lastY;
    if (!dragging && Math.hypot(e.clientX - startX, e.clientY - startY) > 6) {
      dragging = true;
      var host = document.getElementById("rcPlayer");
      if (host) host.classList.add("cc-dragging");
    }
    if (!dragging) return;
    lastX = e.clientX;
    lastY = e.clientY;
    activeCanvas.dispatchEvent(new WheelEvent("wheel", {
      deltaX: -dx,
      deltaY: -dy,
      deltaMode: 0,
      clientX: e.clientX,
      clientY: e.clientY,
      bubbles: true,
      cancelable: true,
      composed: true
    }));
  }, true);
  function endDrag() {
    if (!down) return;
    if (dragging) suppressClick = true;
    down = false;
    dragging = false;
    activeCanvas = null;
    var host = document.getElementById("rcPlayer");
    if (host) host.classList.remove("cc-dragging");
  }
  window.addEventListener("pointerup", endDrag, true);
  window.addEventListener("pointercancel", endDrag, true);
  window.addEventListener("blur", endDrag, true);
  window.addEventListener("click", function (e) {
    if (!suppressClick) return;
    suppressClick = false;
    e.stopImmediatePropagation();
    e.preventDefault();
  }, true);
})();
</script>
""".trimIndent()
