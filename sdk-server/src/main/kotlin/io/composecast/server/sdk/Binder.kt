package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.BrandConfig
import io.composecast.protocol.Component
import io.composecast.protocol.HostLists
import io.composecast.protocol.Modifier
import io.composecast.protocol.PathStep
import io.composecast.protocol.PluralForms
import io.composecast.protocol.RcVersion
import io.composecast.protocol.RepeatItems
import io.composecast.protocol.Roots
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenValue
import io.composecast.protocol.ShowIf
import io.composecast.protocol.Template
import io.composecast.protocol.requiredRcVersion
import io.composecast.protocol.withModifier
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.logging.Logger

/**
 * Shared by all bound screens of one registry: the [DataLoader], the response cache and the bounded
 * thread pools that fetch a screen's sources and included screens in parallel.
 */
internal class DataFetcher(
    val loader: DataLoader,
    val env: (String) -> String?,
    private val cache: DataCache = DataCache(),
    maxConcurrency: Int = DEFAULT_MAX_CONCURRENCY,
) {
    private val fetchExecutor: ExecutorService = boundedPool("composecast-data", maxConcurrency)
    private val includeExecutor: ExecutorService = boundedPool("composecast-include", maxConcurrency)
    private val includePermits = Semaphore(maxConcurrency)

    /**
     * [block] of each of [items], at the same time; the first failure is thrown.
     * Runs extra items inline when all worker permits are busy so nested includes never deadlock.
     */
    fun <T, R> parallel(items: List<T>, block: (T) -> R): List<R> {
        if (items.size < 2) return items.map(block)
        val futures = items.mapIndexed { i, item ->
            if (i > 0 && includePermits.tryAcquire()) {
                try {
                    includeExecutor.submit<Result<R>> {
                        try {
                            runCatching { block(item) }
                        } finally {
                            includePermits.release()
                        }
                    }
                } catch (e: RuntimeException) {
                    includePermits.release()
                    throw e
                }
            } else {
                null
            }
        }
        val inlineResults = items.mapIndexed { i, item ->
            if (futures[i] == null) runCatching { block(item) } else null
        }
        return items.indices.map { i -> (inlineResults[i] ?: futures[i]!!.get()).getOrThrow() }
    }

    /** Starts [request]; the result is served from the cache while fresh. */
    fun submit(request: DataRequest, cacheSeconds: Int): Future<Result<JsonElement>> =
        fetchExecutor.submit<Result<JsonElement>> {
            cache.get(request, cacheSeconds) {
                runCatching { Json.parseToJsonElement(loader.load(request)) }
            }
        }

    companion object {
        internal const val DEFAULT_MAX_CONCURRENCY = 32
        private const val IDLE_THREAD_KEEP_ALIVE_SECONDS = 60L

        private fun boundedPool(name: String, maxThreads: Int): ExecutorService {
            val size = maxThreads.coerceAtLeast(1)
            val factory = ThreadFactory { runnable -> Thread(runnable, name).apply { isDaemon = true } }
            return ThreadPoolExecutor(
                size,
                size,
                IDLE_THREAD_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                LinkedBlockingQueue(),
                factory,
            ).apply { allowCoreThreadTimeOut(true) }
        }
    }
}

/**
 * LRU of data-source responses keyed by resolved URL + headers. Successes live [cacheSeconds]
 * (0 = not cached), failures [failureTtlMillis], so an API outage does not multiply requests.
 */
internal class DataCache(
    private val maxEntries: Int = 256,
    private val failureTtlMillis: Long = 10_000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val value: Result<JsonElement>, val expiresAt: Long)

    private val entries = object : LinkedHashMap<DataRequest, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<DataRequest, Entry>) = size > maxEntries
    }

    fun get(request: DataRequest, cacheSeconds: Int, load: () -> Result<JsonElement>): Result<JsonElement> {
        synchronized(entries) {
            val cached = entries[request]
            if (cached != null && cached.expiresAt > clock()) return cached.value
        }
        val value = load()
        val ttl = if (value.isSuccess) cacheSeconds * 1000L else failureTtlMillis
        if (ttl > 0) synchronized(entries) { entries[request] = Entry(value, clock() + ttl) }
        return value
    }
}

/**
 * A screen with params, data sources or bindings ([ScreenDefinition.isBound]): every [bind] resolves
 * params, fetches the sources in parallel and turns the definition into a concrete one (no
 * templates, repeats expanded) for the unchanged renderer (T-006, ADR 0008).
 *
 * Construction checks what depends on the environment: secrets exist, date patterns are valid.
 */
internal class BoundScreen(
    val definition: ScreenDefinition,
    private val fetcher: DataFetcher,
    private val includes: Includes,
) {
    private val id = definition.id

    /** Minimum RC player version required by this screen and everything it includes; computed once. */
    val requiredRcVersion: RcVersion? by lazy { includes.outline(definition).requiredRcVersion() }

    /** `secret.NAME` → value of `COMPOSECAST_SECRET_NAME`, read once at load. */
    private val secrets: Map<String, String> = buildMap {
        definition.data.forEach { (source, spec) ->
            (listOf(spec.url) + spec.headers.values).flatMap { expressions(it) }.filter { it.root == SECRET }.forEach {
                val name = (it.path.single() as PathStep.Key).name
                val variable = "COMPOSECAST_SECRET_$name"
                val value = fetcher.env(variable)
                requireNotNull(value) { "Screen '$id', data.$source: environment variable $variable is not set" }
                put(name, value)
            }
        }
    }

    private val warned = ConcurrentHashMap.newKeySet<String>()

    init {
        val datePatterns = allTemplates(definition).flatMap { expressions(it) }.flatMap { it.filters }
            .filter { it.name == "date" }.map { it.args.single() }
        datePatterns.forEach { pattern ->
            try {
                formatter(pattern)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("Screen '$id': invalid date pattern '$pattern': ${e.message}", e)
            }
        }
    }

    /**
     * @throws ScreenParameterException when a required param is missing (HTTP 400)
     * @throws DataSourceException when a source fails and there are no `error` components (HTTP 502)
     */
    fun bind(context: RenderContext): ScreenDefinition {
        val params = definition.params.mapValues { (name, spec) ->
            context.params[name] ?: spec.default ?: throw ScreenParameterException("Missing parameter '$name'")
        }
        val paramsJson = JsonObject(params.mapValues { JsonPrimitive(it.value) })
        val secretsJson = JsonObject(secrets.mapValues { JsonPrimitive(it.value) })
        val sourceRoots = mapOf(PARAMS to paramsJson, SECRET to secretsJson)

        val pending = definition.data.mapValues { (name, spec) ->
            val request = DataRequest(
                url = render(spec.url, sourceRoots) { URLEncoder.encode(it, Charsets.UTF_8).replace("+", "%20") },
                headers = spec.headers.mapValues { render(it.value, sourceRoots) },
                timeoutMs = spec.timeoutMs,
            )
            Triple(spec, request, fetcher.submit(request, spec.cacheSeconds))
        }
        val results = pending.mapValues { (name, value) ->
            val (spec, request, future) = value
            val result = try {
                future.get(spec.timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                future.cancel(true)
                Result.failure(IllegalStateException("timeout after ${spec.timeoutMs} ms"))
            }
            result.exceptionOrNull()?.let {
                log.warning("Screen '$id': data source '$name' (${mask(request.url)}) failed: ${reason(it)}")
            }
            result
        }

        val roots = mapOf(PARAMS to paramsJson) + results.mapValues { it.value.getOrNull() ?: JsonNull }
        val failed = results.entries.firstOrNull { (name, result) ->
            result.isFailure && !definition.data.getValue(name).optional
        }
        val title = render(definition.title, roots)
        val toolbar = definition.toolbar?.let { bar ->
            bar.copy(actions = bar.actions.map { it.copy(action = bindAction(it.action, roots)) })
        }
        val boundValues = definition.values.mapValues { (_, spec) ->
            spec.copy(default = render(spec.default, roots))
        }
        fun withComponents(components: List<Component>, values: Map<String, ScreenValue>) = includes.bind(
            ScreenDefinition(
                id,
                title,
                padding = definition.padding,
                live = definition.live,
                plurals = definition.plurals,
                values = values,
                host = definition.host,
                toolbar = toolbar,
                bottomBar = definition.bottomBar,
                components = components,
            ),
            context,
        )
        val bound = try {
            failed?.let { (name, result) ->
                throw DataSourceException("data source '$name' failed: ${reason(result.exceptionOrNull()!!)}")
            }
            withComponents(bindComponents(definition.components, roots), boundValues)
        } catch (e: DataSourceException) {
            // Its own source, or one of an included screen that has no `error` components itself.
            if (definition.error.isEmpty()) throw e
            withComponents(bindComponents(definition.error, mapOf(PARAMS to paramsJson)), emptyMap())
        }
        val problems = bound.contentProblems()
        require(problems.isEmpty()) { "Screen '$id' after binding: ${problems.joinToString("; ")}" }
        return bound
    }

    private fun bindComponents(list: List<Component>, roots: Map<String, JsonElement>): List<Component> =
        list.flatMap { c -> bindComponent(c, roots) }

    private fun bindComponent(c: Component, roots: Map<String, JsonElement>): List<Component> = when (c) {
        is Component.Text -> listOf(c.copy(text = render(c.text, roots), modifier = bindModifier(c.modifier, roots)))
        is Component.Image -> withUrl("image", c.url, roots) {
            c.copy(url = it, alt = render(c.alt, roots), modifier = bindModifier(c.modifier, roots))
        }
        is Component.Icon -> withUrl("icon", c.url, roots) {
            c.copy(url = it, alt = render(c.alt, roots), modifier = bindModifier(c.modifier, roots))
        }
        is Component.Model3d -> withUrl("model3d", c.url, roots) { url ->
            c.bound(url, { render(it, roots) }, bindModifier(c.modifier, roots))
        }
        is Component.Divider, is Component.Spacer, is Component.Slider ->
            listOf(c.withModifier(bindModifier(c.modifier, roots)))
        is Component.Card ->
            listOf(c.copy(children = bindComponents(c.children, roots), modifier = bindModifier(c.modifier, roots)))
        is Component.Button -> listOf(
            c.copy(
                label = render(c.label, roots),
                action = bindAction(c.action, roots),
                icon = c.icon?.let { render(it, roots).ifBlank { null } },
                modifier = bindModifier(c.modifier, roots),
            ),
        )
        is Component.Gauge -> listOf(
            c.copy(
                value = render(c.value, roots),
                label = render(c.label, roots),
                modifier = bindModifier(c.modifier, roots),
            ),
        )
        is Component.Donut -> listOf(c.bound({ render(it, roots) }, bindModifier(c.modifier, roots)))
        is Component.Progress ->
            listOf(c.copy(value = render(c.value, roots), modifier = bindModifier(c.modifier, roots)))
        is Component.Chart -> listOf(
            c.copy(
                values = render(c.values, roots),
                labels = c.labels.map { render(it, roots) },
                modifier = bindModifier(c.modifier, roots),
            ),
        )
        is Component.Rating ->
            listOf(c.copy(value = render(c.value, roots), modifier = bindModifier(c.modifier, roots)))
        is Component.Sparkline ->
            listOf(c.copy(values = render(c.values, roots), modifier = bindModifier(c.modifier, roots)))
        is Component.Kpi -> listOf(
            c.copy(
                value = render(c.value, roots),
                label = render(c.label, roots),
                caption = render(c.caption, roots),
                modifier = bindModifier(c.modifier, roots),
            ),
        )
        is Component.Stepper -> listOf(
            c.copy(text = c.text?.let { render(it, roots) }, modifier = bindModifier(c.modifier, roots)),
        )
        is Component.Custom -> listOf(
            c.copy(args = bindArgs(c.args, roots), modifier = bindModifier(c.modifier, roots)),
        )
        // Still an include, with its params filled in: [Includes.bind] puts the screen there.
        is Component.Include -> listOf(
            c.copy(params = c.params.mapValues { render(it.value, roots) }, modifier = bindModifier(c.modifier, roots)),
        )
        is Component.Expandable -> listOf(
            c.copy(
                title = render(c.title, roots),
                content = bindComponents(c.content, roots),
                modifier = bindModifier(c.modifier, roots),
            ),
        )
        is Component.Tabs -> bindTabs(c, roots)
        is Component.Switch -> listOf(
            c.copy(label = render(c.label, roots), modifier = bindModifier(c.modifier, roots)),
        )
        is Component.Checkbox -> listOf(
            c.copy(label = render(c.label, roots), modifier = bindModifier(c.modifier, roots)),
        )
        is Component.RadioGroup -> listOf(
            c.copy(options = c.options.map { render(it, roots) }, modifier = bindModifier(c.modifier, roots)),
        )
        is Component.Segmented -> listOf(
            c.copy(options = c.options.map { render(it, roots) }, modifier = bindModifier(c.modifier, roots)),
        )
        is Component.TextField -> bindTextField(c, roots)
        is Component.Column ->
            listOf(c.copy(children = bindComponents(c.children, roots), modifier = bindModifier(c.modifier, roots)))
        is Component.Row ->
            listOf(c.copy(children = bindComponents(c.children, roots), modifier = bindModifier(c.modifier, roots)))
        is Component.ButtonGroup ->
            listOf(c.copy(children = bindComponents(c.children, roots), modifier = bindModifier(c.modifier, roots)))
        is Component.Box ->
            listOf(c.copy(children = bindComponents(c.children, roots), modifier = bindModifier(c.modifier, roots)))
        is Component.FitBox ->
            listOf(c.copy(children = bindComponents(c.children, roots), modifier = bindModifier(c.modifier, roots)))
        is Component.Flow, is Component.Grid, is Component.Carousel ->
            c.childLists().map { (_, children) ->
                c.withChildren(bindComponents(children, roots), bindModifier(c.modifier, roots))
            }
        is Component.Repeat -> bindRepeat(c, roots)
    }

    private fun bindRepeat(c: Component.Repeat, roots: Map<String, JsonElement>): List<Component> {
        HostLists.listOf(c.items, definition.host)?.let { return bindHostRepeat(c, it, roots) }
        val items = items(c.items, roots).let { all -> c.limit?.let { all.take(it) } ?: all }
        return if (items.isEmpty()) {
            bindComponents(c.empty, roots)
        } else {
            items.flatMapIndexed { i, item ->
                bindComponents(c.template, roots + (c.alias to item) + (INDEX to JsonPrimitive(i)))
            }
        }
    }

    /**
     * A repeat over a host list (T-085): `size` rows whose `{{alias.field}}` become the row's cell
     * variables `{{host.<list>_<i>_<field>}}` (filters kept), each row shown while
     * `<list>__count > i`, `empty` while `count < 1`. No item value is known here, by design.
     */
    private fun bindHostRepeat(c: Component.Repeat, list: String, roots: Map<String, JsonElement>): List<Component> {
        val spec = definition.host.getValue(list)
        val count = HostLists.count(list)
        fun Component.showIfHost(name: String, atLeast: Float? = null, below: Float? = null): Component {
            val showIf = (modifier.showIf ?: ShowIf()).copy(host = name, hostAtLeast = atLeast, hostBelow = below)
            return withModifier(modifier.copy(showIf = showIf))
        }
        val rows = (0 until spec.size).flatMap { i ->
            val item = JsonObject(spec.fields.associateWith { JsonPrimitive(HOST_REF + HostLists.cell(list, i, it)) })
            bindComponents(c.template, roots + (c.alias to item) + (INDEX to JsonPrimitive(i)))
                .map { it.showIfHost(count, atLeast = i + 1f) }
        }
        return rows + bindComponents(c.empty, roots).map { it.showIfHost(count, below = 1f) }
    }

    /** The [component] with its bound url; without one it is left out (a list item may have no picture). */
    private inline fun withUrl(
        type: String,
        template: String,
        roots: Map<String, JsonElement>,
        component: (url: String) -> Component,
    ): List<Component> {
        val url = render(template, roots)
        if (url.isNotBlank()) return listOf(component(url))
        warnOnce("$type:$template") { "Screen '$id': $type url '$template' is empty after binding; skipped" }
        return emptyList()
    }

    private fun bindTextField(c: Component.TextField, roots: Map<String, JsonElement>): List<Component> = listOf(
        c.copy(
            value = render(c.value, roots),
            placeholder = c.placeholder?.let { render(it, roots) },
            modifier = bindModifier(c.modifier, roots),
        ),
    )

    private fun bindTabs(c: Component.Tabs, roots: Map<String, JsonElement>): List<Component> = listOf(
        c.copy(
            tabs = c.tabs.map { tab ->
                tab.copy(label = render(tab.label, roots), children = bindComponents(tab.children, roots))
            },
            modifier = bindModifier(c.modifier, roots),
        ),
    )

    private fun items(items: RepeatItems, roots: Map<String, JsonElement>): List<JsonElement> = when (items) {
        is RepeatItems.Path -> evaluatePath(Template.parsePath(items.path), roots) as? JsonArray ?: emptyList()
        is RepeatItems.Zip -> {
            val arrays = items.arrays.mapValues { evaluatePath(Template.parsePath(it.value), roots) as? JsonArray }
            if (arrays.values.any { it == null }) {
                emptyList()
            } else {
                val size = arrays.values.minOf { it!!.size }
                (0 until size).map { i -> JsonObject(arrays.mapValues { it.value!![i] }) }
            }
        }
    }

    /** Args of a custom component; a brand color (T-081) stays for the renderer. */
    private fun bindArgs(args: Map<String, String>, roots: Map<String, JsonElement>): Map<String, String> =
        args.mapValues { (_, v) -> if (BrandConfig.colorField(v) != null) v else render(v, roots) }

    /** Only the action is bindable (colors and sizes are not data). */
    private fun bindModifier(m: Modifier, roots: Map<String, JsonElement>): Modifier {
        val boundAction = m.action?.let { bindAction(it, roots) }
        val boundLongPress = m.longPressAction?.let { bindAction(it, roots) }
        val boundDoubleTap = m.doubleTapAction?.let { bindAction(it, roots) }
        val boundSemantics = m.semantics?.let { s ->
            s.copy(
                description = s.description?.let { render(it, roots) },
                stateDescription = s.stateDescription?.let { render(it, roots) },
            )
        }
        val boundVisibility = m.visibility?.let { vis ->
            vis.copy(id = render(vis.id, roots))
        }
        return if (boundAction == m.action && boundLongPress == m.longPressAction &&
            boundDoubleTap == m.doubleTapAction && boundSemantics == m.semantics && boundVisibility == m.visibility
        ) {
            m
        } else {
            m.copy(
                action = boundAction,
                longPressAction = boundLongPress,
                doubleTapAction = boundDoubleTap,
                semantics = boundSemantics,
                visibility = boundVisibility,
            )
        }
    }

    private fun bindAction(action: Action, roots: Map<String, JsonElement>): Action = when (action) {
        is Action.Navigate ->
            Action.Navigate(render(action.screen, roots), action.params.mapValues { render(it.value, roots) })
        is Action.OpenUrl -> Action.OpenUrl(render(action.url, roots))
        is Action.Reload -> action
        is Action.Track ->
            Action.Track(render(action.event, roots), action.params.mapValues { render(it.value, roots) })
        is Action.Custom -> Action.Custom(render(action.payload, roots))
        is Action.Toggle -> Action.Toggle(render(action.target, roots))
        is Action.Show -> Action.Show(render(action.target, roots))
        is Action.Hide -> Action.Hide(render(action.target, roots))
        // `value` stays unbound: it is an on-device {{host.x}}/{{values.x}} reference (ADR 0042).
        is Action.Event ->
            Action.Event(render(action.name, roots), action.args.mapValues { render(it.value, roots) }, action.value)
    }

    /** [text] with every `{{ }}` replaced; `{{values.*}}`, `{{host.*}}` and `{{device.*}}` stay for the renderer;
     * [escape] applies to substituted values. */
    private fun render(text: String, roots: Map<String, JsonElement>, escape: (String) -> String = { it }): String {
        if (!Template.hasBindings(text)) return text
        return template(text).parts.joinToString("") { part ->
            when (part) {
                is Template.Literal -> part.text
                is Template.Expression -> if (part.root in ON_DEVICE_ROOTS) {
                    "{{${part.text}}}"
                } else {
                    hostCell(part, roots) ?: escape(text(evaluate(part, roots)))
                }
            }
        }
    }

    /** `{{c.name}}` in a host-list repeat → `{{host.<cell>}}` for the renderer (T-085; validation forbids filters). */
    private fun hostCell(expression: Template.Expression, roots: Map<String, JsonElement>): String? {
        val ref = (evaluatePath(expression, roots) as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (ref == null || !ref.startsWith(HOST_REF)) return null
        return "{{${Roots.HOST}.${ref.removePrefix(HOST_REF)}}}"
    }

    private fun evaluate(expression: Template.Expression, roots: Map<String, JsonElement>): JsonElement? {
        val value = evaluatePath(expression, roots)
        if (value == null && expression.filters.none { it.name == "default" || it.name == "lookup" }) {
            warnOnce(expression.text) { "Screen '$id': {{${expression.text}}} is missing in the data; rendered empty" }
        }
        return expression.filters.fold(value) { current, filter ->
            // Path arguments (T-041) become the text of their value in the same scope ("" if missing).
            val args = filter.args.mapIndexed { i, arg ->
                filter.paths[i]?.let { text(evaluatePath(it, roots)) } ?: arg
            }
            Filters.apply(filter.name, args, current, definition.lookups, definition.plurals)
        }
    }

    private fun evaluatePath(expression: Template.Expression, roots: Map<String, JsonElement>): JsonElement? {
        var current: JsonElement? = roots[expression.root]
        for (step in expression.path) {
            current = when (step) {
                is PathStep.Key -> (current as? JsonObject)?.get(step.name)
                is PathStep.Index -> (current as? JsonArray)?.getOrNull(step.index)
            }
        }
        return current?.takeUnless { it is JsonNull }
    }

    private fun mask(text: String): String = secrets.values.fold(text) { acc, secret ->
        if (secret.isEmpty()) {
            acc
        } else {
            acc.replace(secret, "***").replace(URLEncoder.encode(secret, Charsets.UTF_8), "***")
        }
    }

    private fun reason(e: Throwable): String =
        mask((e.message ?: e.javaClass.simpleName).lineSequence().first().take(200))

    private inline fun warnOnce(key: String, message: () -> String) {
        if (warned.add(key)) log.warning(message())
    }

    /** The filters of `{{ … | filter}}`; names and arities are validated by the model (protocol `Filters`). */
    internal object Filters {
        fun apply(
            name: String,
            args: List<String>,
            value: JsonElement?,
            lookups: Map<String, Map<String, String>>,
            plurals: Map<String, PluralForms>,
        ): JsonElement? = when (name) {
            "round" -> value?.let { number(it) }?.setScale(args.firstOrNull()?.toInt() ?: 0, RoundingMode.HALF_UP)
                ?.let { JsonPrimitive(it.toPlainString()) }
            "number" -> value?.let { number(it) }?.let { formatNumber(it, args) }?.let(::JsonPrimitive)
            "plural" -> value?.let { number(it) }?.let { n ->
                JsonPrimitive(plurals.getValue(args.single()).of(n))
            }
            "date" -> value?.let { temporal(text(it)) }?.let {
                try {
                    JsonPrimitive(formatter(args.single()).format(it))
                } catch (_: Exception) {
                    null // the pattern needs fields the value lacks (HH on a date)
                }
            }
            "lookup" -> lookups.getValue(args.single()).let { table ->
                (table[text(value)] ?: table["*"])?.let(::JsonPrimitive)
            }
            "default" -> if (value == null || text(value).isEmpty()) JsonPrimitive(args.single()) else value
            "upper" -> value?.let { JsonPrimitive(text(it).uppercase(Locale.ROOT)) }
            "lower" -> value?.let { JsonPrimitive(text(it).lowercase(Locale.ROOT)) }
            "append" -> JsonPrimitive(text(value) + args.single())
            "plain" -> value?.let { JsonPrimitive(plain(text(it))) }
            else -> error("unknown filter '$name'") // rejected by ScreenDefinition.problems()
        }

        /** Formats [value] with 3-digit grouping and fixed decimals, matching on-device `TextFromFloat` (T-020). */
        internal fun formatNumber(value: BigDecimal, args: List<String>): String {
            val decimals = args.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 4) ?: 0
            val (groupSep, decSep) = when (args.getOrNull(1)) {
                "eu" -> '.' to ','
                "space" -> ' ' to ','
                else -> ',' to '.'
            }
            val scaled = value.setScale(decimals, RoundingMode.HALF_UP).toPlainString()
            val sign = if (scaled.startsWith("-")) "-" else ""
            val unsigned = scaled.removePrefix("-")
            val dot = unsigned.indexOf('.')
            val intPart = if (dot >= 0) unsigned.substring(0, dot) else unsigned
            val fracPart = if (dot >= 0) unsigned.substring(dot + 1) else ""
            val grouped = buildString {
                intPart.forEachIndexed { idx, ch ->
                    if (idx > 0 && (intPart.length - idx) % 3 == 0) append(groupSep)
                    append(ch)
                }
            }
            return if (decimals > 0) "$sign$grouped$decSep$fracPart" else "$sign$grouped"
        }

        /** HTML → text: paragraphs and line breaks become newlines, tags go, entities are decoded. */
        internal fun plain(html: String): String = html
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</p>\\s*<p[^>]*>"), "\n\n")
            .replace(Regex("<[^>]*>"), "")
            .replace(Regex("&(#\\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);")) { match ->
                val entity = match.groupValues[1]
                when {
                    entity.startsWith("#x") -> entity.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                    entity.startsWith("#") -> entity.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                    else -> ENTITIES[entity]
                } ?: match.value
            }
            .trim()

        private val ENTITIES = mapOf(
            "amp" to "&",
            "lt" to "<",
            "gt" to ">",
            "quot" to "\"",
            "apos" to "'",
            "nbsp" to "\u00A0",
        )

        private fun number(value: JsonElement) = (value as? JsonPrimitive)?.content?.toBigDecimalOrNull()

        private fun temporal(text: String): TemporalAccessor? = listOf<(String) -> TemporalAccessor>(
            OffsetDateTime::parse,
            LocalDateTime::parse,
            LocalDate::parse,
            LocalTime::parse,
        ).firstNotNullOfOrNull { parse -> runCatching { parse(text) }.getOrNull() }
    }

    companion object {
        private val log = Logger.getLogger(BoundScreen::class.java.name)
        private const val PARAMS = "params"
        private const val SECRET = "secret"
        private const val INDEX = "\$index"

        /** Marks a host-list cell in a repeat item (never a real data value: starts with U+0000). */
        private const val HOST_REF = "\u0000host:"

        /** Expressions the renderer compiles into on-device expressions: the Binder leaves them in the text. */
        private val ON_DEVICE_ROOTS = setOf(Roots.VALUES, Roots.HOST, Roots.DEVICE, Roots.INPUTS)

        private val templates = ConcurrentHashMap<String, Template>()
        private val formatters = ConcurrentHashMap<String, DateTimeFormatter>()

        private fun template(text: String): Template = templates.getOrPut(text) { Template.parse(text) }

        private fun formatter(pattern: String): DateTimeFormatter =
            formatters.getOrPut(pattern) { DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH) }

        private fun expressions(text: String): List<Template.Expression> =
            if (Template.hasBindings(text)) template(text).expressions else emptyList()

        /**
         * Text of a value: strings as-is, integral numbers without `.0` (`21.0` → `21`), other
         * numbers and booleans as JSON, objects/arrays as compact JSON, missing → empty.
         */
        internal fun text(value: JsonElement?): String = when (value) {
            null, JsonNull -> ""
            is JsonPrimitive -> if (value.isString) {
                value.content
            } else {
                val number = value.content.toBigDecimalOrNull()
                if (number != null && number.signum() != 0 && number.stripTrailingZeros().scale() <= 0) {
                    number.toBigInteger().toString()
                } else if (number != null && number.signum() == 0) {
                    "0"
                } else {
                    value.content
                }
            }
            else -> value.toString()
        }

        private fun allTemplates(definition: ScreenDefinition): List<String> {
            fun components(list: List<Component>): List<String> = list.flatMap { c ->
                val nested = c.childLists().flatMap { (_, children) -> components(children) }
                c.strings().map { it.second } + nested
            }
            return listOf(definition.title) + components(definition.components) + components(definition.error) +
                definition.data.values.flatMap { listOf(it.url) + it.headers.values }
        }
    }
}

/** [this] with every text field passed through [render] and the already bound [modifier]. */
private fun Component.Donut.bound(render: (String) -> String, modifier: Modifier): Component.Donut = copy(
    segments = segments.map { it.copy(value = render(it.value)) },
    unit = render(unit),
    label = render(label),
    caption = render(caption),
    modifier = modifier,
)

private fun Component.Model3d.bound(url: String, render: (String) -> String, modifier: Modifier): Component.Model3d =
    copy(url = url, alt = render(alt), rotation = render(rotation), modifier = modifier)

/** The same flow, grid or carousel with other [children] and [modifier]. */
private fun Component.withChildren(children: List<Component>, modifier: Modifier): Component = when (this) {
    is Component.Flow -> copy(children = children, modifier = modifier)
    is Component.Grid -> copy(children = children, modifier = modifier)
    is Component.Carousel -> copy(children = children, modifier = modifier)
    else -> error("$this has no plain list of children")
}
