package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.ActionCodec
import io.composecast.protocol.Alignment
import io.composecast.protocol.Arrangement
import io.composecast.protocol.ButtonVariant
import io.composecast.protocol.Capitalization
import io.composecast.protocol.ChartKind
import io.composecast.protocol.Component
import io.composecast.protocol.ContentScale
import io.composecast.protocol.DataSource
import io.composecast.protocol.DonutSegment
import io.composecast.protocol.FontWeight
import io.composecast.protocol.HostLists
import io.composecast.protocol.HostType
import io.composecast.protocol.HostVariable
import io.composecast.protocol.ImeAction
import io.composecast.protocol.InputFilter
import io.composecast.protocol.KeyboardType
import io.composecast.protocol.Live
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.protocol.ParamSpec
import io.composecast.protocol.PluralForms
import io.composecast.protocol.RepeatItems
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenValue
import io.composecast.protocol.ScrollDirection
import io.composecast.protocol.TabItem
import io.composecast.protocol.TextAlign
import io.composecast.protocol.TextOverflow
import io.composecast.protocol.TextStyle
import io.composecast.protocol.Toolbar
import io.composecast.protocol.ValueAnimation

@DslMarker
public annotation class ScreenDslMarker

/**
 * Components of a screen, a `repeat` template or an `error` state. Strings may contain
 * `{{ … }}` bindings (T-006); they are validated when the screen is added to the registry.
 */
@ScreenDslMarker
public open class ComponentsBuilder internal constructor(private val context: String) {
    internal val components = mutableListOf<Component>()

    /** [style]: `h1`, `h2`, `h3`, `body`, `caption` ([TextStyle]). */
    public fun text(
        text: String,
        style: String = "body",
        color: String? = null,
        fontWeight: FontWeight? = null,
        fontSize: Int? = null,
        textAlign: TextAlign? = null,
        maxLines: Int? = null,
        overflow: TextOverflow? = null,
        marquee: Boolean = false,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Text(
            text = text,
            style = TextStyle.fromKey(style),
            color = color,
            fontWeight = fontWeight,
            fontSize = fontSize,
            textAlign = textAlign,
            maxLines = maxLines,
            overflow = overflow,
            marquee = marquee,
            modifier = modifier,
        )
    }

    public fun image(
        url: String,
        alt: String = "",
        contentScale: ContentScale? = null,
        alpha: Float? = null,
        aspectRatio: Float? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Image(url, alt, contentScale, alpha, aspectRatio, modifier)
    }

    /** Small image rendered with `Fit` scaling at [size] dp (default 24). */
    public fun icon(url: String, alt: String = "", size: Int = 24, modifier: Modifier = Modifier.NONE) {
        components += Component.Icon(url, alt, size, modifier)
    }

    /**
     * A 3D model from a `.glb` file at [url] (T-105), turned by [rotation] degrees around its vertical
     * axis (a number or a `{{binding}}`, e.g. `{{values.x}}` of a slider); [dragToRotate] lets a
     * sideways drag turn it. 240 dp high unless [modifier] sets a height.
     */
    public fun model3d(
        url: String,
        alt: String = "",
        rotation: String = "0",
        dragToRotate: Boolean = true,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Model3d(url, alt, rotation, false.takeUnless { dragToRotate }, modifier)
    }

    /** Horizontal rule of [thickness] dp (default 1). */
    public fun divider(thickness: Int = 1, color: String? = null, modifier: Modifier = Modifier.NONE) {
        components += Component.Divider(thickness, color, modifier)
    }

    /** Ring filled to [value] (a number or a `{{binding}}`) between [min] and [max] (T-047). */
    public fun gauge(
        value: String,
        min: Float = 0f,
        max: Float = 100f,
        label: String = "",
        color: String? = null,
        trackColor: String? = null,
        size: Int = 120,
        thickness: Int = 12,
        segments: Int = 1,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Gauge(value, min, max, label, color, trackColor, size, thickness, segments, modifier)
    }

    /** Ring split into [segments] sized by their share of [total] (or of their sum) (T-096). */
    @Suppress("LongParameterList") // mirrors Component.Donut's fields, like the other component builders
    public fun donut(
        segments: List<DonutSegment>,
        total: Float? = null,
        showTotal: Boolean = false,
        unit: String = "",
        label: String = "",
        caption: String = "",
        labelColor: String? = null,
        trackColor: String? = null,
        frameColor: String? = null,
        size: Int = 160,
        thickness: Int = 12,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Donut(
            segments, total, showTotal, unit, label, caption, labelColor, trackColor, frameColor, size, thickness,
            modifier,
        )
    }

    /** Bar filled to [value] (a number or a `{{binding}}`) between [min] and [max] (T-018). */
    public fun progress(
        value: String,
        min: Float = 0f,
        max: Float = 100f,
        color: String? = null,
        trackColor: String? = null,
        height: Int = 8,
        segments: Int = 1,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Progress(value, min, max, color, trackColor, height, segments, modifier)
    }

    /** Bar or area chart of [values] with optional [labels] below (T-018). */
    public fun chart(
        values: String,
        kind: ChartKind = ChartKind.Bar,
        labels: List<String> = emptyList(),
        min: Float? = null,
        max: Float? = null,
        color: String? = null,
        height: Int = 160,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Chart(kind, values, labels, min, max, color, height, modifier)
    }

    /** Star rating of [value] out of [max] (1..10, default 5), each star [size] dp (T-018). */
    public fun rating(
        value: String,
        max: Int = 5,
        size: Int = 20,
        color: String? = null,
        trackColor: String? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Rating(value, max, size, color, trackColor, modifier)
    }

    /** Line through [values] (`"3, 5, 2"` or a `{{binding}}` to a JSON array of numbers) (T-047). */
    public fun sparkline(
        values: String,
        min: Float? = null,
        max: Float? = null,
        color: String? = null,
        height: Int = 64,
        thickness: Int = 2,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Sparkline(values, min, max, color, height, thickness, modifier)
    }

    /** Key figure: small [label], big [value], optional [caption] (T-047). */
    public fun kpi(
        value: String,
        label: String = "",
        caption: String = "",
        color: String? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Kpi(value, label, caption, color, modifier)
    }

    /** Horizontal slider updating screen value [controls] locally on the device (no server round-trip). */
    public fun slider(
        controls: String,
        step: Float? = null,
        color: String? = null,
        trackColor: String? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Slider(controls, step, color, trackColor, modifier)
    }

    /**
     * Minus and plus buttons changing screen value [controls] by [step] locally on the device,
     * within its range; [text] replaces the number in the middle.
     */
    public fun stepper(
        controls: String,
        step: Float = 1f,
        text: String? = null,
        color: String? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Stepper(controls, step, text, color, modifier)
    }

    /** Editable text field backed by RC `TextInputLayout` (T-021, ADR 0056; requires RC alpha25). */
    @Suppress("LongParameterList")
    public fun textField(
        name: String,
        value: String = "",
        placeholder: String? = null,
        keyboard: KeyboardType = KeyboardType.Text,
        imeAction: ImeAction = ImeAction.Done,
        multiLine: Boolean = false,
        maxLength: Int? = null,
        filter: InputFilter = InputFilter.None,
        capitalization: Capitalization = Capitalization.None,
        autoCorrect: Boolean = false,
        commitOnDone: Boolean = false,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.TextField(
            name = name,
            value = value,
            placeholder = placeholder,
            keyboard = keyboard,
            imeAction = imeAction,
            multiLine = multiLine,
            maxLength = maxLength,
            filter = filter,
            capitalization = capitalization,
            autoCorrect = autoCorrect,
            commitOnDone = commitOnDone,
            modifier = modifier,
        )
    }

    /** A custom component (raw RC JSON, ADR 0033) by [component] id; [args] fill its params (bindable). */
    public fun custom(component: String, args: Map<String, String> = emptyMap(), modifier: Modifier = Modifier.NONE) {
        components += Component.Custom(component, args, modifier)
    }

    /** The components of [screen], another screen of the app, with [params] for it (T-109). */
    public fun include(screen: String, params: Map<String, String> = emptyMap(), modifier: Modifier = Modifier.NONE) {
        components += Component.Include(screen, params, modifier)
    }

    /** Vertical container with card defaults (16 dp padding, 12 dp corner radius, surface background). */
    public fun card(modifier: Modifier = Modifier.NONE, spacing: Int = 0, children: ComponentsBuilder.() -> Unit) {
        components += Component.Card(nested(children), spacing, modifier)
    }

    /** A tappable button; [action] is emitted as a Remote Compose host action ([ActionCodec]). */
    public fun button(
        label: String,
        action: Action,
        variant: ButtonVariant = ButtonVariant.Filled,
        icon: String? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Button(label, action, variant, icon, modifier)
    }

    /**
     * Convenience for the wire form, e.g. `navigate:onboarding` or `open_url:https://example.com`
     * (grammar in [ActionCodec]). Unknown or malformed actions fail when the screen is built.
     */
    public fun button(
        label: String,
        action: String,
        variant: ButtonVariant = ButtonVariant.Filled,
        icon: String? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        val decoded = requireNotNull(ActionCodec.decode(action)) {
            "$context, button '$label': unknown or malformed action '$action'. " +
                "Expected navigate:<screen>, open_url:<url>, reload:, track:<event> or custom:<payload>"
        }
        button(label, decoded, variant, icon, modifier)
    }

    /** Empty space of [height] dp along the parent's direction (a width inside a row). */
    public fun spacer(height: Int = 8, modifier: Modifier = Modifier.NONE) {
        components += Component.Spacer(height, modifier)
    }

    /** A section that expands and collapses locally on the device without a server request (T-008). */
    public fun expandable(
        title: String,
        expanded: Boolean = false,
        modifier: Modifier = Modifier.NONE,
        content: ComponentsBuilder.() -> Unit,
    ) {
        components += Component.Expandable(title = title, content = nested(content), expanded = expanded, modifier)
    }

    /** Tabbed container switching locally on the device without a server request (T-017). */
    public fun tabs(
        selected: Int = 0,
        controls: String? = null,
        modifier: Modifier = Modifier.NONE,
        block: TabsBuilder.() -> Unit,
    ) {
        val builder = TabsBuilder(context)
        builder.block()
        components +=
            Component.Tabs(tabs = builder.items, selected = selected, controls = controls, modifier = modifier)
    }

    /** On-device toggle switch (T-017). */
    public fun switch(
        label: String,
        checked: Boolean = false,
        controls: String? = null,
        color: String? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Switch(label, checked, controls, color, modifier)
    }

    /** On-device checkbox (T-017). */
    public fun checkbox(
        label: String,
        checked: Boolean = false,
        controls: String? = null,
        color: String? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Checkbox(label, checked, controls, color, modifier)
    }

    /** On-device single-choice radio group (T-017). */
    public fun radioGroup(
        options: List<String>,
        selected: Int = 0,
        controls: String? = null,
        color: String? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.RadioGroup(options, selected, controls, color, modifier)
    }

    /** On-device segmented control (T-017). */
    public fun segmented(
        options: List<String>,
        selected: Int = 0,
        controls: String? = null,
        color: String? = null,
        modifier: Modifier = Modifier.NONE,
    ) {
        components += Component.Segmented(options, selected, controls, color, modifier)
    }

    /** Children stacked vertically, [spacing] dp apart (T-012). */
    public fun column(
        modifier: Modifier = Modifier.NONE,
        horizontalAlignment: Alignment = Alignment.Start,
        verticalArrangement: Arrangement = Arrangement.Start,
        spacing: Int = 0,
        collapsible: Boolean = false,
        children: ComponentsBuilder.() -> Unit,
    ) {
        components += Component.Column(
            nested(children),
            horizontalAlignment,
            verticalArrangement,
            spacing,
            collapsible,
            modifier,
        )
    }

    /**
     * Buttons sharing the row's width; the pressed one grows and pushes its neighbors aside
     * (2..5 `button`s only).
     */
    public fun buttonGroup(
        modifier: Modifier = Modifier.NONE,
        spacing: Int = 8,
        children: ComponentsBuilder.() -> Unit,
    ) {
        components += Component.ButtonGroup(nested(children), spacing, modifier)
    }

    /** Children side by side, [spacing] dp apart (T-012). */
    public fun row(
        modifier: Modifier = Modifier.NONE,
        horizontalArrangement: Arrangement = Arrangement.Start,
        verticalAlignment: Alignment = Alignment.Start,
        spacing: Int = 0,
        collapsible: Boolean = false,
        children: ComponentsBuilder.() -> Unit,
    ) {
        components += Component.Row(
            nested(children),
            horizontalArrangement,
            verticalAlignment,
            spacing,
            collapsible,
            modifier,
        )
    }

    /** Children stacked on top of each other, aligned in the box (T-012). */
    public fun box(
        modifier: Modifier = Modifier.NONE,
        horizontalAlignment: Alignment = Alignment.Start,
        verticalAlignment: Alignment = Alignment.Start,
        children: ComponentsBuilder.() -> Unit,
    ) {
        components += Component.Box(nested(children), horizontalAlignment, verticalAlignment, modifier)
    }

    /** Shows the first child that fits within the available bounds (T-015). */
    public fun fitBox(
        modifier: Modifier = Modifier.NONE,
        horizontalAlignment: Alignment = Alignment.Start,
        verticalAlignment: Alignment = Alignment.Start,
        children: ComponentsBuilder.() -> Unit,
    ) {
        components += Component.FitBox(nested(children), horizontalAlignment, verticalAlignment, modifier)
    }

    /** Children laid out horizontally and wrapped onto new lines (T-014). */
    public fun flow(
        modifier: Modifier = Modifier.NONE,
        horizontalAlignment: Alignment = Alignment.Start,
        verticalAlignment: Alignment = Alignment.Start,
        maxItemsInEachRow: Int? = null,
        maxLines: Int? = null,
        children: ComponentsBuilder.() -> Unit,
    ) {
        components += Component.Flow(
            nested(children),
            horizontalAlignment,
            verticalAlignment,
            maxItemsInEachRow,
            maxLines,
            modifier,
        )
    }

    /** Equal-width grid of [columns] columns, [spacing] dp apart (T-014). */
    public fun grid(
        columns: Int,
        modifier: Modifier = Modifier.NONE,
        spacing: Int = 0,
        children: ComponentsBuilder.() -> Unit,
    ) {
        components += Component.Grid(columns, nested(children), spacing, modifier)
    }

    /** Pages moved with a finger that come to rest on a page, with dots below (T-106). */
    public fun carousel(
        modifier: Modifier = Modifier.NONE,
        pageFraction: Float = 1f,
        spacing: Int = 8,
        indicator: Boolean = true,
        color: String? = null,
        children: ComponentsBuilder.() -> Unit,
    ) {
        components += Component.Carousel(nested(children), pageFraction, spacing, indicator, color, modifier)
    }

    /** Horizontally scrolling row (T-014). */
    public fun gallery(
        modifier: Modifier = Modifier.NONE,
        verticalAlignment: Alignment = Alignment.Start,
        spacing: Int = 8,
        children: ComponentsBuilder.() -> Unit,
    ): Unit = row(
        modifier = modifier.copy(scroll = ScrollDirection.Horizontal),
        verticalAlignment = verticalAlignment,
        spacing = spacing,
        children = children,
    )

    /** [template] for each element of the array at [path], bound as `{{<alias>}}` and `{{$index}}`. */
    public fun repeat(
        path: String,
        alias: String = "item",
        limit: Int? = null,
        empty: (ComponentsBuilder.() -> Unit)? = null,
        template: ComponentsBuilder.() -> Unit,
    ): Unit = repeat(RepeatItems.Path(path), alias, limit, empty, template)

    /** [template] for each index of the parallel arrays in [zip] (name → path), bound as `{{<alias>.<name>}}`. */
    public fun repeat(
        zip: Map<String, String>,
        alias: String = "item",
        limit: Int? = null,
        empty: (ComponentsBuilder.() -> Unit)? = null,
        template: ComponentsBuilder.() -> Unit,
    ): Unit = repeat(RepeatItems.Zip(zip), alias, limit, empty, template)

    private fun repeat(
        items: RepeatItems,
        alias: String,
        limit: Int?,
        empty: (ComponentsBuilder.() -> Unit)?,
        template: ComponentsBuilder.() -> Unit,
    ) {
        components += Component.Repeat(
            items = items,
            alias = alias,
            limit = limit,
            template = nested(template),
            empty = empty?.let { nested(it) } ?: emptyList(),
        )
    }

    internal fun nested(block: ComponentsBuilder.() -> Unit): List<Component> =
        ComponentsBuilder(context).apply(block).components.toList()
}

/**
 * Kotlin DSL for one screen; builds a [ScreenDefinition] (the same model JSON files decode to).
 * Content is validated by [ScreenDefinition.validate] when the screen is added to the registry.
 */
@ScreenDslMarker
public class ScreenBuilder internal constructor(public val id: String) : ComponentsBuilder("Screen '$id'") {
    public var title: String = id

    /** dp between the screen's edges and its components; null = 0 (edge to edge). */
    public var padding: Padding? = null

    /** The native top app bar the app draws (T-086, ADR 0061); null = title and back arrow only. */
    public var toolbar: Toolbar? = null

    /** Whether the app's bottom navigation bar is shown with this screen (T-086). */
    public var bottomBar: Boolean = true
    private val params = linkedMapOf<String, ParamSpec>()
    private val data = linkedMapOf<String, DataSource>()
    private val lookups = linkedMapOf<String, Map<String, String>>()
    private val plurals = linkedMapOf<String, PluralForms>()
    private val values = linkedMapOf<String, ScreenValue>()
    private val host = linkedMapOf<String, HostVariable>()
    private var error = emptyList<Component>()
    private var live: Live? = null

    /** Declares an on-device numeric value read as `{{values.<name>}}` and written by
     * e.g. `slider(name)` or [animate]. */
    public fun value(
        name: String,
        default: Float = 0f,
        min: Float = 0f,
        max: Float = 100f,
        animate: ValueAnimation? = null,
    ) {
        val text = if (default % 1f == 0f) default.toInt().toString() else default.toString()
        values[name] = ScreenValue(default = text, min = min, max = max, animate = animate)
    }

    /** Declares an on-device numeric value whose [default] is a number or a `{{...}}` server binding. */
    public fun value(
        name: String,
        default: String,
        min: Float = 0f,
        max: Float = 100f,
        animate: ValueAnimation? = null,
    ) {
        values[name] = ScreenValue(default = default, min = min, max = max, animate = animate)
    }

    /**
     * Declares a value the **host app** owns and sets on the shown document without a refetch
     * (T-068, ADR 0042); read as `{{host.<name>}}`. [default] is a literal shown until the app
     * sets one (`ComposeCastHostState`).
     */
    public fun host(name: String, type: HostType = HostType.Text, default: String = "") {
        host[name] = HostVariable(type = type, default = default)
    }

    /**
     * Declares a **host list** (T-085): items the app owns and fills on the device
     * (`ComposeCastHostState.setList`); show it with `repeat("host.<name>", alias) { … }`, reading
     * `{{<alias>.<field>}}`. [size] rows are in the document (1..[HostLists.MAX_SIZE]).
     */
    public fun hostList(name: String, fields: List<String>, size: Int) {
        host[name] = HostVariable(type = HostType.List, fields = fields, size = size)
    }

    /** Makes this a live screen (T-047, ADR 0029): apps receive its changes every [everyMs] ms. */
    public fun live(everyMs: Int = Live.DEFAULT_EVERY_MS) {
        live = Live(everyMs)
    }

    /** A query parameter read as `{{params.<name>}}`; no [default] = required (HTTP 400 when missing). */
    public fun param(name: String, default: String? = null) {
        params[name] = ParamSpec(default)
    }

    /** An HTTP JSON data source bound as `{{<name>.path}}` ([DataSource]). */
    public fun data(
        name: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 5000,
        cacheSeconds: Int = 60,
        optional: Boolean = false,
    ) {
        data[name] = DataSource(url, headers, timeoutMs, cacheSeconds, optional)
    }

    /** A value table for `{{x | lookup:<name>}}`; key `"*"` is the fallback. */
    public fun lookup(name: String, table: Map<String, String>) {
        lookups[name] = table
    }

    /**
     * The forms of a word for `{{x | plural:<name>}}` (T-103), e.g.
     * `PluralForms("en", one = "item", other = "items")`.
     */
    public fun plural(name: String, forms: PluralForms) {
        plurals[name] = forms
    }

    /** Shown instead of the components when a non-optional data source fails (may bind `{{params.x}}`). */
    public fun error(block: ComponentsBuilder.() -> Unit) {
        error = nested(block)
    }

    internal fun build(): ScreenDefinition = ScreenDefinition(
        id = id,
        title = title,
        padding = padding,
        params = params.toMap(),
        data = data.toMap(),
        live = live,
        lookups = lookups.toMap(),
        plurals = plurals.toMap(),
        values = values.toMap(),
        host = host.toMap(),
        toolbar = toolbar,
        bottomBar = if (bottomBar) null else false,
        components = components.toList(),
        error = error,
    )
}

/** Builder for tabs inside [ComponentsBuilder.tabs] (T-017). */
@ScreenDslMarker
public class TabsBuilder internal constructor(private val context: String) {
    internal val items: MutableList<TabItem> = mutableListOf()

    public fun tab(label: String, children: ComponentsBuilder.() -> Unit) {
        items += TabItem(label, ComponentsBuilder(context).apply(children).components)
    }
}
