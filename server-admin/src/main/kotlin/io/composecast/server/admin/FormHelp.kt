package io.composecast.server.admin

/** Short help by field name; the rest is self-explaining or in docs/screen-json-format.md. */
internal val FIELD_HELP = mapOf(
    "padding" to "dp on each side",
    "width" to "dp, fill or wrap",
    "height" to "dp, fill or wrap",
    "weight" to "share of the free space in a row/column",
    "spacing" to "dp between children",
    "cornerRadius" to "dp",
    "url" to "https://… (may use {{bindings}})",
    "text" to "may use {{bindings}}",
    "items" to "pick a list of the data, or type a path (e.g. meteo.daily.time) or {\"name\": \"path\", …}",
    "params" to "JSON object, e.g. {\"id\": \"{{item.id}}\"}",
    "data" to "JSON: data sources by name (docs/screen-json-format.md)",
    "lookups" to "JSON: value tables for the lookup filter",
    "values" to "JSON: on-device values by name, e.g. {\"volume\": {\"default\": \"40\", \"min\": 0, \"max\": 100}}",
    "controls" to "screen value updated by this control (declare in Screen → Values)",
    "segments" to "split into this many parts with gaps (1 = continuous), filled one after another",
    "visibility" to "show/hide this component on-device when another element triggers toggle/show/hide",
    "showIf" to "show only while device conditions hold (window width/height in dp, RC API level)",
    "target" to "visibility id of the component(s) to toggle, show, or hide",
    "transition" to "enter/exit animation (fade, slideTop, slideBottom, slideLeft, slideRight, none)",
    "durationMs" to "animation duration in milliseconds",
    "fillFraction" to "0–1 of the parent's width",
)
