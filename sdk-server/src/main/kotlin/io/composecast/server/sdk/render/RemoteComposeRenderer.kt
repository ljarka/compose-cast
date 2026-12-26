package io.composecast.server.sdk.render

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.WireBuffer
import androidx.compose.remote.core.operations.BitmapData
import androidx.compose.remote.core.operations.DataListFloat
import androidx.compose.remote.core.operations.FloatConstant
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.TextData
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.types.IntegerConstant
import androidx.compose.remote.core.types.LongConstant
import androidx.compose.remote.creation.JvmRcPlatformServices
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcCanvas
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.verticalScroll
import androidx.compose.remote.creation.json.RcJsonBridge
import androidx.compose.remote.creation.json.RemoteComposeJsonParser
import androidx.compose.remote.creation.profile.Profile
import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.Padding
import io.composecast.protocol.PluralForms
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ThemedColor
import io.composecast.server.sdk.ImageCache
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.sdk.ImageMode
import io.composecast.server.sdk.UnsupportedClientVersionException
import io.composecast.server.sdk.glb.GlbModel
import io.composecast.server.sdk.glb.GlbReader
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger
import javax.imageio.ImageIO

/**
 * Entry point of the `render` package — the only place in compose-cast that talks to the Remote
 * Compose creation API (ADR 0002, rule R1).
 *
 * As of remote-compose 1.0.0-alpha20 the whole creation API is `@RestrictTo(LIBRARY_GROUP)`
 * and may change between alphas, so it is deliberately kept behind this internal package:
 * this file (document, profiles, images), `Modifiers.kt` (box model), `Nodes.kt` (dispatch, text),
 * `Containers.kt`, `Images.kt`, `Model3d.kt`, `Interactive.kt` (button, expandable), `Mappings.kt`,
 * `Style.kt`.
 */
internal class RemoteComposeRenderer(
    brand: BrandConfig?,
    private val imageLoader: ImageLoader,
    /** Custom components by id (ADR 0033), checked by the registry ([CustomEntry.broken]). */
    private val components: Map<String, CustomEntry> = emptyMap(),
) {
    private val background = parseColor(brand?.backgroundColor ?: DEFAULT_BACKGROUND)
    private val darkBackground = brand?.darkBackgroundColor?.let(::parseColor) ?: DARK_BACKGROUND_COLOR
    private val darkPrimary = brand?.darkPrimaryColor?.let(::parseColor)
        ?: brand?.primaryColor?.let(::parseColor)
        ?: DARK_PRIMARY_COLOR
    private val darkSecondary = brand?.darkSecondaryColor?.let(::parseColor)
        ?: brand?.secondaryColor?.let(::parseColor)
        ?: darkPrimary
    private val darkSurface = brand?.darkSurfaceColor?.let(::parseColor) ?: DARK_SURFACE_COLOR
    private val darkText = brand?.darkTextColor?.let(::parseColor) ?: DARK_TEXT_COLOR
    private val darkOutline = brand?.darkOutlineColor?.let(::parseColor) ?: DARK_DIVIDER_COLOR

    /** Images fetched so far, shared by all (concurrent) renders of one registry. */
    private val images = ImageCache<EncodedImage>()

    /** 3D models read so far; few, because one can take a few MB. */
    private val models = ImageCache<GlbModel>(maxEntries = 16)
    private val profiles = ConcurrentHashMap<Pair<Int, Int>, RcProfile>()

    private val env = RenderEnv(
        primary = parseColor(brand?.primaryColor ?: DEFAULT_PRIMARY),
        surface = brand?.surfaceColor?.let(::parseColor) ?: SURFACE_COLOR,
        text = brand?.textColor?.let(::parseColor) ?: TEXT_COLOR,
        outline = brand?.outlineColor?.let(::parseColor) ?: DIVIDER_COLOR,
        palette = ThemePalette(
            background = ColorPair(background, darkBackground),
            primary = ColorPair(parseColor(brand?.primaryColor ?: DEFAULT_PRIMARY), darkPrimary),
            secondary = ColorPair(
                brand?.secondaryColor?.let(::parseColor) ?: parseColor(brand?.primaryColor ?: DEFAULT_PRIMARY),
                darkSecondary,
            ),
            onPrimary = ColorPair(
                ON_PRIMARY,
                if (isLightColor(darkPrimary)) DARK_ON_LIGHT_PRIMARY else ON_PRIMARY,
            ),
            surface = ColorPair(brand?.surfaceColor?.let(::parseColor) ?: SURFACE_COLOR, darkSurface),
            text = ColorPair(brand?.textColor?.let(::parseColor) ?: TEXT_COLOR, darkText),
            outline = ColorPair(brand?.outlineColor?.let(::parseColor) ?: DIVIDER_COLOR, darkOutline),
        ),
    ) { url ->
        images.get(url, ::fetch)
    }

    /** `{{brand.<field>}}` in custom component bodies: the brand's colors with the renderer's defaults. */
    val brandColors: Map<String, String> = mapOf(
        "primaryColor" to hex(env.primary),
        "secondaryColor" to (brand?.secondaryColor ?: hex(env.primary)),
        "backgroundColor" to hex(background),
        "surfaceColor" to hex(env.surface),
        "textColor" to hex(env.text),
        "outlineColor" to hex(env.outline),
    )

    /** Dark-mode counterparts of [brandColors] for `addThemedColor` in custom components. */
    val darkBrandColors: Map<String, String> = mapOf(
        "primaryColor" to hex(darkPrimary),
        "secondaryColor" to hex(darkSecondary),
        "backgroundColor" to hex(darkBackground),
        "surfaceColor" to hex(darkSurface),
        "textColor" to hex(darkText),
        "outlineColor" to hex(darkOutline),
    )

    private fun profile(level: Int, mask: Int): RcProfile = this.profiles.computeIfAbsent(level to mask) { (l, m) ->
        RcProfile(
            Profile(l, m, PlatformServices) { info, p, tag -> RemoteComposeWriter(info, null, p, tag) },
            false,
        )
    }

    /** A throw-away writer for checking a custom component body before it touches a real document. */
    private fun scratchWriter(): RemoteComposeWriter =
        RemoteComposeWriter(profile(MAX_API_LEVEL, DEFAULT_PROFILES).profile, *HEADER_TAGS)

    /**
     * Every problem of [definition] (ADR 0033): its own [ComponentDefinition.problems], the whitelist
     * (before and after substituting sample arguments) and a trial parse. Empty = usable.
     */
    fun componentProblems(definition: ComponentDefinition): List<String> {
        val own = definition.problems()
        if (own.isNotEmpty()) return own
        val sampleArgs = RcJsonComponents.sampleArgs(definition)
        val sample = RcJsonComponents.substitute(definition, sampleArgs, brandColors, darkBrandColors)
        val whitelist = (
            RcJsonComponents.bodyProblems(definition.body, substituted = false) +
                RcJsonComponents.bodyProblems(sample, substituted = true)
            ).distinct()
        if (whitelist.isNotEmpty()) return whitelist
        return listOfNotNull(
            RcJsonComponents.parseProblem(definition, sampleArgs, brandColors, darkBrandColors, ::scratchWriter)
                ?.let { "body: $it" },
        )
    }

    /**
     * The document of [screen]. With [dataUpdate] the header marks it as a data-update document
     * (`DOC_DATA_UPDATE`): a player that already shows the same structure only replaces its
     * texts, numbers, arrays and images by id (live screens, ADR 0029).
     */
    fun render(
        screen: ScreenDefinition,
        apiLevel: Int = MAX_API_LEVEL,
        profiles: Int = DEFAULT_PROFILES,
        dataUpdate: Boolean = false,
        imageMode: ImageMode = ImageMode.Embedded,
        imageBaseUrl: String? = null,
    ): ByteArray {
        if (apiLevel < MIN_API_LEVEL) {
            throw UnsupportedClientVersionException(
                MIN_API_LEVEL,
                "Client RC API level $apiLevel is below minimum supported $MIN_API_LEVEL",
            )
        }
        val targetLevel = minOf(apiLevel, MAX_API_LEVEL)
        val targetProfiles = (profiles and DEFAULT_PROFILES).let { if (it == 0) DEFAULT_PROFILES else it }
        val profile = profile(targetLevel, targetProfiles)
        return try {
            val tags = if (dataUpdate) UPDATE_TAGS else HEADER_TAGS
            val writer = RemoteComposeWriter(profile.profile, *tags)
            writer.root {
                RcCanvas(writer) {
                    val theme = ThemeColors.allocate(writer, env.palette)
                    val values = ScreenValues.allocate(this, writer, screen)
                    val host = HostStates.allocate(this, screen)
                    val inputs = InputStates.allocate(this, screen)
                    val visibility = VisibilityStates.allocate(this, screen)
                    val showIf = ShowIfStates.allocate(this, writer, screen, host)
                    val tilt = TiltValues.allocate(this, screen)
                    val reactions = Reactions.allocate(this, screen)
                    val states = RenderStates(values, visibility, showIf, host, inputs, tilt, reactions, screen.plurals)
                    val clientImageRefs = when (imageMode) {
                        ImageMode.Embedded -> ClientImageRefs.EMPTY
                        ImageMode.ClientNamed -> ClientImageRefs.allocateNamed(this, screen)
                        ImageMode.ClientUrl -> ClientImageRefs.allocateUrl(this, screen, imageBaseUrl)
                    }
                    val custom = CustomContext(components, brandColors, darkBrandColors, targetLevel, ::scratchWriter)
                    val pad = screen.padding ?: Padding(0)
                    val documentModels = readModels(screen)
                    // Textures of 3D models are always embedded; images only when the client does not load them.
                    val textures = documentModels.textures
                    val documentImages = if (imageMode != ImageMode.Embedded) {
                        prepareDocumentImages(textures.keys, fetch = textures::get)
                    } else {
                        prepareDocumentImages(collectImageUrls(screen.components) + textures.keys) { url ->
                            textures[url] ?: images.get(url, ::fetch)
                        }
                    }
                    val models = documentModels.write(this, writer, dataUpdate, documentImages)
                    val renderEnv = env.withRenderState(
                        writer,
                        theme,
                        states,
                        custom = custom,
                        screenPaddingX = (pad.start + pad.end).toFloat(),
                        clientImageRefs = clientImageRefs,
                        models = models,
                        loadImage = documentImages,
                    )
                    renderScreen(renderEnv, screen, pad)
                }
            }
            writer.encodeToByteArray()
        } catch (e: Exception) {
            if (targetLevel < MAX_API_LEVEL) {
                throw UnsupportedClientVersionException(
                    targetLevel + 1,
                    "Screen '${screen.id}' requires a newer RC API level than $targetLevel: ${e.message}",
                    e,
                )
            }
            throw e
        }
    }

    /** The screen's components in a column that scrolls, and over it the canvas for [Reactions], if any. */
    private fun RcScope.renderScreen(env: RenderEnv, screen: ScreenDefinition, pad: Padding) {
        val reactions = env.reactions ?: return renderContent(env, screen, pad)
        Box(Modifier.fillMaxSize()) {
            renderContent(env, screen, pad)
            reactions.render(this, env)
        }
    }

    private fun RcScope.renderContent(env: RenderEnv, screen: ScreenDefinition, pad: Padding) {
        Column(
            Modifier.fillMaxSize().background(env.theme.background).verticalScroll().let { root ->
                if (pad == Padding(0)) {
                    root
                } else {
                    root.padding(
                        start = pad.start.toFloat(),
                        top = pad.top.toFloat(),
                        end = pad.end.toFloat(),
                        bottom = pad.bottom.toFloat(),
                    )
                }
            },
        ) {
            renderChildren(env, screen.components, Slot(Axis.Vertical) { m, w -> m.weight(w) })
        }
    }

    private fun fetch(url: String): EncodedImage? = try {
        val bytes = imageLoader.load(url)
        val decoded = ImageIO.read(ByteArrayInputStream(bytes))
            ?: error("unsupported image format (supported: PNG, JPEG, GIF, BMP)")
        EncodedImage(bytes, decoded.width, decoded.height)
    } catch (e: Exception) {
        log.warning("Image '$url' not embedded, showing placeholder: ${e.message}")
        null
    }

    private fun readModels(screen: ScreenDefinition) = DocumentModels(
        collectModelUrls(screen.components)
            .mapNotNull { url -> models.get(url, ::fetchModel)?.let { url to it } }
            .toMap(),
    )

    private fun fetchModel(url: String): GlbModel? = try {
        GlbReader.read(imageLoader.load(url)).also {
            if (it.triangles > GlbReader.SMOOTH_TRIANGLES) {
                log.warning(
                    "3D model '$url' has ${it.triangles} triangles: turning it or scrolling past it may stutter " +
                        "on phones, up to ${GlbReader.SMOOTH_TRIANGLES} are smooth",
                )
            }
        }
    } catch (e: Exception) {
        log.warning("3D model '$url' not embedded, showing placeholder: ${e.message}")
        null
    }

    /** JVM platform services that understand [EncodedImage]. */
    private object PlatformServices : RcPlatformServices by JvmRcPlatformServices() {
        private val jvm = JvmRcPlatformServices()
        override fun imageToByteArray(image: Any): ByteArray? =
            (image as? EncodedImage)?.bytes ?: jvm.imageToByteArray(image)
        override fun getImageWidth(image: Any): Int = (image as? EncodedImage)?.width ?: jvm.getImageWidth(image)
        override fun getImageHeight(image: Any): Int = (image as? EncodedImage)?.height ?: jvm.getImageHeight(image)
        override fun isAlpha8Image(image: Any): Boolean = if (image is EncodedImage) false else jvm.isAlpha8Image(image)
    }

    companion object {
        private val log = Logger.getLogger(RemoteComposeRenderer::class.java.name)

        /**
         * `Header.DOC_DENSITY_BEHAVIOR` requires API level 8+ in RC alpha23
         * (`RemoteComposeWriter.filterAndValidateTags`), so 8 is the minimum supported level.
         */
        const val MIN_API_LEVEL = 8
        const val MAX_API_LEVEL = CoreDocument.DOCUMENT_API_LEVEL
        const val DEFAULT_PROFILES = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL

        /** All sizes in the document are dp/sp; without this the player mixes pixels and dp. */
        private val HEADER_TAGS = arrayOf(
            RemoteComposeWriter.HTag(Header.DOC_DENSITY_BEHAVIOR, CoreDocument.DENSITY_BEHAVIOR_DP),
        )

        private val UPDATE_TAGS = HEADER_TAGS + RemoteComposeWriter.HTag(Header.DOC_DATA_UPDATE, 1)

        /**
         * A hash of everything in [bytes] that a data update cannot change: every operation's
         * encoding, except the replaceable values (`CoreDocument.applyUpdate`: texts, floats,
         * integers, longs, float arrays, bitmaps), which count only by type and id. Two documents
         * with the same structure can be turned into each other by a data-update document. Equal
         * texts share one id (docs/remote-compose.md behavior 21), so data can change structure.
         */
        fun structure(bytes: ByteArray): String {
            val document = CoreDocument()
            document.initFromBuffer(RemoteComposeBuffer.fromInputStream(bytes.inputStream()))
            val digest = MessageDigest.getInstance("SHA-256")
            fun visit(operations: List<Operation>) {
                for (op in operations) {
                    val replaceable = when (op) {
                        is TextData -> op.mTextId
                        is FloatConstant -> op.mId
                        is IntegerConstant -> op.mId
                        is LongConstant -> op.mId
                        is DataListFloat -> op.mId
                        is BitmapData -> op.mImageId
                        else -> null
                    }
                    when {
                        replaceable != null -> digest.update("${op.javaClass.simpleName}#$replaceable;".toByteArray())
                        op is Header -> Unit // carries the DOC_DATA_UPDATE flag itself
                        else -> {
                            val wire = WireBuffer()
                            op.write(wire)
                            digest.update(op.javaClass.simpleName.toByteArray())
                            digest.update(wire.buffer, 0, wire.size)
                        }
                    }
                    if (op is Container) visit(op.list)
                }
            }
            visit(document.operations)
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        /** Decodes a document with the Remote Compose core reader and dumps its operation tree. */
        fun describe(bytes: ByteArray): String {
            val document = CoreDocument()
            document.initFromBuffer(RemoteComposeBuffer.fromInputStream(bytes.inputStream()))
            return document.toNestedString()
        }

        /** Total uncompressed RGBA bitmap memory (bytes) as Remote Compose `CoreDocument` computes it. */
        fun bitmapMemory(bytes: ByteArray): Long {
            val document = CoreDocument()
            document.initFromBuffer(RemoteComposeBuffer.fromInputStream(bytes.inputStream()))
            return document.bitmapMemory()
        }

        private fun hex(argb: Int) = "#%08X".format(argb)

        /** Parses `#RRGGBB` or `#AARRGGBB` into an ARGB int. */
        internal fun parseColor(hex: String): Int {
            val digits = hex.removePrefix("#")
            val argb = when (digits.length) {
                6 -> "FF$digits"
                8 -> digits
                else -> throw IllegalArgumentException("Invalid color '$hex', expected #RRGGBB or #AARRGGBB")
            }
            return argb.toLong(16).toInt()
        }

        private fun isLightColor(argb: Int): Boolean {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            return (0.299 * r + 0.587 * g + 0.114 * b) > 160.0
        }
    }
}

/** A light + dark ARGB color pair for one brand role. */
internal data class ColorPair(val light: Int, val dark: Int)

/** Resolved light + dark ARGB pairs for one brand, emitted once per document as [ThemeColors]. */
internal class ThemePalette(
    val background: ColorPair,
    val primary: ColorPair,
    val secondary: ColorPair,
    val onPrimary: ColorPair,
    val surface: ColorPair,
    val text: ColorPair,
    val outline: ColorPair,
)

/** Per-document RC themed color IDs (`remoteThemedColor`), switching locally with `player.setTheme`. */
internal class ThemeColors(
    val background: RcColor,
    val primary: RcColor,
    val onPrimary: RcColor,
    val surface: RcColor,
    val text: RcColor,
    val mutedText: RcColor,
    val outline: RcColor,
    val placeholder: RcColor,
    private val allocateSecondary: () -> RcColor,
) {
    /** Allocated lazily so screens that do not reference `{{brand.secondaryColor}}` stay byte-identical. */
    val secondary: RcColor by lazy(allocateSecondary)

    companion object {
        private const val RGB_MASK = 0x00FFFFFF
        private const val MUTED_ALPHA = 0xA6000000.toInt()

        fun allocate(writer: RemoteComposeWriter, p: ThemePalette): ThemeColors {
            fun themed(name: String, light: Int, dark: Int): RcColor =
                rcColorOf(writer.addThemedColor(name, 0.toShort(), 0.toShort(), light, dark).toInt())
            fun themed(name: String, pair: ColorPair): RcColor = themed(name, pair.light, pair.dark)
            return ThemeColors(
                background = themed("brand.bg", p.background),
                primary = themed("brand.primary", p.primary),
                onPrimary = themed("brand.onPrimary", p.onPrimary),
                surface = themed("brand.surface", p.surface),
                text = themed("brand.text", p.text),
                mutedText = themed(
                    "brand.muted",
                    (p.text.light and RGB_MASK) or MUTED_ALPHA,
                    (p.text.dark and RGB_MASK) or MUTED_ALPHA,
                ),
                outline = themed("brand.outline", p.outline),
                placeholder = themed("brand.placeholder", PLACEHOLDER_COLOR, DARK_PLACEHOLDER_COLOR),
                allocateSecondary = { themed("brand.secondary", p.secondary) },
            )
        }
    }
}

/** Per-document reactive state holders allocated once before rendering the component tree. */
internal class RenderStates(
    val values: ScreenValues = ScreenValues.EMPTY,
    val visibility: VisibilityStates = VisibilityStates.EMPTY,
    val showIf: ShowIfStates = ShowIfStates.EMPTY,
    val host: HostStates = HostStates.EMPTY,
    val inputs: InputStates = InputStates.EMPTY,
    val tilt: TiltValues? = null,
    val reactions: Reactions? = null,
    val plurals: Map<String, PluralForms> = emptyMap(),
) {
    companion object {
        val EMPTY = RenderStates()
    }
}

/**
 * What node renderers need from the renderer: the brand's colors (defaults from `Style.kt` when the
 * brand leaves them out, T-040) and the image cache.
 */
internal class RenderEnv(
    val primary: Int,
    val surface: Int,
    val text: Int,
    val outline: Int,
    val palette: ThemePalette,
    private val activeTheme: ThemeColors? = null,
    private val activeWriter: RemoteComposeWriter? = null,
    private val states: RenderStates = RenderStates.EMPTY,
    val custom: CustomContext = CustomContext.EMPTY,
    /** dp: the screen's own padding, start + end (`ScreenDefinition.padding`; images size by it). */
    val screenPaddingX: Float = 0f,
    private val loadImage: (String) -> EncodedImage?,
) {
    val values: ScreenValues get() = states.values
    val visibility: VisibilityStates get() = states.visibility
    val showIf: ShowIfStates get() = states.showIf
    val host: HostStates get() = states.host
    val inputs: InputStates get() = states.inputs
    val tilt: TiltValues? get() = states.tilt
    val reactions: Reactions? get() = states.reactions
    val plurals: Map<String, PluralForms> get() = states.plurals

    /** One RC JSON parser per document (custom components, ADR 0033), on the active [writer]. */
    private val parser by lazy { RcJsonBridge.parser(writer) }
    private val customColors by lazy { ThemedColorRegistry(writer, parser) }

    fun jsonParser(): RemoteComposeJsonParser = parser

    fun themedColors(): ThemedColorRegistry = customColors

    /** Light/dark pairs of `{{themed:…}}` colors (T-020) already allocated in this render pass. */
    private val themedPairs = mutableMapOf<Pair<Int, Int>, RcColor>()

    /** A `{{themed:light|dark}}` color as one RC `ColorTheme` op in `Global` per distinct pair. */
    private fun themedPair(light: String, dark: String): RcColor {
        val pair = RemoteComposeRenderer.parseColor(light) to RemoteComposeRenderer.parseColor(dark)
        return themedPairs.getOrPut(pair) {
            val name = "themed.${themedPairs.size}"
            writer.beginGlobal()
            val id = try {
                writer.addThemedColor(name, 0.toShort(), 0.toShort(), pair.first, pair.second).toInt()
            } finally {
                writer.endGlobal()
            }
            rcColorOf(id)
        }
    }

    /**
     * Resolves a `{{brand.<field>}}` color token (T-071) or a `{{themed:light|dark}}` pair (T-020) to its
     * RC themed [RcColor], or null if [value] is plain hex.
     */
    fun brandColor(value: String): RcColor? = ThemedColor.parse(value)?.let { (l, d) -> themedPair(l, d) }
        ?: when (BrandConfig.tokenField(value)) {
            "primaryColor" -> theme.primary
            "secondaryColor" -> theme.secondary
            "backgroundColor" -> theme.background
            "surfaceColor" -> theme.surface
            "textColor" -> theme.text
            "outlineColor" -> theme.outline
            else -> null
        }

    /** The active themed RC colors for the current render pass. */
    val theme: ThemeColors
        get() = checkNotNull(activeTheme) { "RenderEnv has no active ThemeColors" }

    /** Pre-allocated `USER:image:<url>` refs when the client loads images itself (ADR 0049). */
    var clientImageRefs: ClientImageRefs = ClientImageRefs.EMPTY

    /** The 3D models written into this document, by url; a failed one is missing (alt text). */
    var models: Map<String, WrittenModel> = emptyMap()

    /** The active RC writer for the current render pass (used by `ScreenValues` / `Slider`). */
    val writer: RemoteComposeWriter
        get() = checkNotNull(activeWriter) { "RenderEnv has no active RemoteComposeWriter" }

    /** Returns a per-render view carrying the active [writer], [theme], and [states]. */
    fun withRenderState(
        writer: RemoteComposeWriter,
        theme: ThemeColors,
        states: RenderStates,
        custom: CustomContext = CustomContext.EMPTY,
        screenPaddingX: Float = 0f,
        clientImageRefs: ClientImageRefs = ClientImageRefs.EMPTY,
        models: Map<String, WrittenModel> = emptyMap(),
        loadImage: (String) -> EncodedImage? = this.loadImage,
    ): RenderEnv {
        val renderEnv = RenderEnv(
            primary,
            surface,
            text,
            outline,
            palette,
            theme,
            writer,
            states,
            custom,
            screenPaddingX,
            loadImage,
        )
        renderEnv.clientImageRefs = clientImageRefs
        renderEnv.models = models
        return renderEnv
    }

    /** The fetched image, or null (failed or rejected: callers render the alt text). */
    fun image(url: String): EncodedImage? = loadImage(url)
}

/** Original encoded bytes plus size; embedded as-is, so JPEGs are not re-encoded as PNG. */
internal class EncodedImage(val bytes: ByteArray, val width: Int, val height: Int) {
    /** Uncompressed RGBA bytes as Remote Compose `CoreDocument.calculateBitmapMemory()` counts it. */
    val bitmapMemoryBytes: Long get() = width.toLong() * height.toLong() * 4L
}
