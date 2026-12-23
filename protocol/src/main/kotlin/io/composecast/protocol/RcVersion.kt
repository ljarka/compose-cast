package io.composecast.protocol

/**
 * Parsed Remote Compose release version (e.g. `1.0.0-alpha25`, `1.0.0-beta01`, `1.0.0`) used by the
 * server's post-alpha23 capability gate (T-021, ADR 0056). Pre-release stages sort before stable:
 * `alpha < beta < rc < stable`.
 */
public data class RcVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val stage: Stage = Stage.Stable,
    val stageNumber: Int = 0,
) : Comparable<RcVersion> {
    public enum class Stage(internal val rank: Int) {
        Alpha(0),
        Beta(1),
        Rc(2),
        Stable(3),
    }

    override fun compareTo(other: RcVersion): Int = compareValuesBy(
        this,
        other,
        { it.major },
        { it.minor },
        { it.patch },
        { it.stage.rank },
        { it.stageNumber },
    )

    override fun toString(): String = when (stage) {
        Stage.Stable -> "$major.$minor.$patch"
        Stage.Alpha -> "$major.$minor.$patch-alpha${stageNumber.toString().padStart(2, '0')}"
        Stage.Beta -> "$major.$minor.$patch-beta${stageNumber.toString().padStart(2, '0')}"
        Stage.Rc -> "$major.$minor.$patch-rc${stageNumber.toString().padStart(2, '0')}"
    }

    public companion object {
        /** First Remote Compose release with `LAYOUT_TEXT_INPUT` (op 60) and the 3D operations (110–120). */
        public val ALPHA_25: RcVersion = RcVersion(1, 0, 0, Stage.Alpha, 25)

        private val PATTERN = Regex("""^(\d+)\.(\d+)\.(\d+)(?:-(alpha|beta|rc)(\d+))?$""")

        /**
         * Parses a Remote Compose version string, or returns `null` when malformed or legacy (e.g.
         * pre-T-072 `"1.0"`).
         */
        public fun parse(raw: String): RcVersion? {
            val match = PATTERN.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            val stageRaw = match.groupValues[4]
            if (stageRaw.isEmpty()) return RcVersion(major, minor, patch)
            val stage = when (stageRaw) {
                "alpha" -> Stage.Alpha
                "beta" -> Stage.Beta
                "rc" -> Stage.Rc
                else -> return null
            }
            val num = match.groupValues[5].toIntOrNull() ?: return null
            return RcVersion(major, minor, patch, stage, num)
        }
    }
}

/**
 * Minimum Remote Compose player version required to decode this screen without crashing on unknown
 * opcodes (ADR 0056), or `null` when every component works on the baseline alpha23 player.
 */
public fun ScreenDefinition.requiredRcVersion(): RcVersion? =
    listOfNotNull(requiredRcVersion(components), requiredRcVersion(error)).maxOrNull()

private fun requiredRcVersion(list: List<Component>): RcVersion? {
    var needed: RcVersion? = null
    for (component in list) {
        val own = when (component) {
            is Component.TextField, is Component.Model3d -> RcVersion.ALPHA_25
            else -> null
        }
        if (own != null && (needed == null || own > needed)) needed = own
        for ((_, children) in component.childLists()) {
            val child = requiredRcVersion(children)
            if (child != null && (needed == null || child > needed)) needed = child
        }
    }
    return needed
}
