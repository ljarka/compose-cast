package io.composecast.protocol

/**
 * Host lists (T-085): items that live only on the phone (contacts in the app's database) shown by a
 * server-driven `repeat`. A list `contacts` with fields `name`, `phone` and `size` 50 becomes, in
 * the document, 50 rows whose cells are text host variables `contacts_<i>_<field>`, plus one float
 * `contacts__count`. Row `i` shows only while `count > i` (`showIf`), and the repeat's `empty`
 * shows while `count < 1`. The app writes the cells and the count with
 * `ComposeCastHostState.setList` on the device, so the server never sees an item value.
 *
 * Shared by the server (expansion, validation) and the Android SDK (cell names).
 */
public object HostLists {
    /** Most rows one document may hold: RC has no lazy list, and 500 rows scroll with jank (T-085 spike). */
    public const val MAX_SIZE: Int = 200

    /** The text host variable of [field] in row [index] of [list]. */
    public fun cell(list: String, index: Int, field: String): String = "${list}_${index}_$field"

    /** The float host variable holding how many rows of [list] are filled (0..size). */
    public fun count(list: String): String = "${list}__count"

    /**
     * [host] with every [HostType.List] replaced by its scalar variables (cells: text, default `""`;
     * count: float, default `0`); scalars stay. What the renderer declares and validation resolves.
     */
    public fun expand(host: Map<String, HostVariable>): Map<String, HostVariable> {
        if (host.values.none { it.type == HostType.List }) return host
        val out = linkedMapOf<String, HostVariable>()
        host.forEach { (name, spec) ->
            if (spec.type != HostType.List) {
                out[name] = spec
            } else {
                for (i in 0 until spec.size) {
                    spec.fields.forEach { field -> out[cell(name, i, field)] = HostVariable(HostType.Text, "") }
                }
                out[count(name)] = HostVariable(HostType.Float, "0")
            }
        }
        return out
    }

    /** The host list a `repeat` iterates (`items: "host.<list>"`), or null for a data repeat. */
    public fun listOf(items: RepeatItems, host: Map<String, HostVariable>): String? {
        val path = (items as? RepeatItems.Path)?.path ?: return null
        val expression = try {
            Template.parsePath(path)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (expression.root != Roots.HOST) return null
        val name = (expression.path.singleOrNull() as? PathStep.Key)?.name ?: return null
        return name.takeIf { host[it]?.type == HostType.List }
    }
}
