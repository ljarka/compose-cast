@file:Suppress("MatchingDeclarationName")

package io.composecast.authoring

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One brand color role: its field names (light, dark) and whether the light one must be set. */
internal enum class BrandRole(val label: String, val field: String, val required: Boolean) {
    Primary("Primary", "primaryColor", true),
    Secondary("Secondary", "secondaryColor", true),
    Background("Background", "backgroundColor", true),
    Surface("Surface (cards)", "surfaceColor", false),
    Text("Text", "textColor", false),
    Outline("Outline (dividers)", "outlineColor", false),
}

internal fun BrandColors.get(role: BrandRole, dark: Boolean): String? = when (role) {
    BrandRole.Primary -> if (dark) darkPrimaryColor else primaryColor
    BrandRole.Secondary -> if (dark) darkSecondaryColor else secondaryColor
    BrandRole.Background -> if (dark) darkBackgroundColor else backgroundColor
    BrandRole.Surface -> if (dark) darkSurfaceColor else surfaceColor
    BrandRole.Text -> if (dark) darkTextColor else textColor
    BrandRole.Outline -> if (dark) darkOutlineColor else outlineColor
}

/** [value] for the role; empty = unset (null) for the optional ones. */
internal fun BrandColors.with(role: BrandRole, dark: Boolean, value: String): BrandColors {
    val optional = value.trim().ifEmpty { null }
    return when (role) {
        BrandRole.Primary -> if (dark) copy(darkPrimaryColor = optional) else copy(primaryColor = value.trim())
        BrandRole.Secondary -> if (dark) copy(darkSecondaryColor = optional) else copy(secondaryColor = value.trim())
        BrandRole.Background ->
            if (dark) copy(darkBackgroundColor = optional) else copy(backgroundColor = value.trim())
        BrandRole.Surface -> if (dark) copy(darkSurfaceColor = optional) else copy(surfaceColor = optional)
        BrandRole.Text -> if (dark) copy(darkTextColor = optional) else copy(textColor = optional)
        BrandRole.Outline -> if (dark) copy(darkOutlineColor = optional) else copy(outlineColor = optional)
    }
}

private val HEX_COLOR = Regex("#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})")

/** A `#RRGGBB` / `#AARRGGBB` color, or null. */
internal fun parseHex(value: String?): Color? {
    val text = value?.trim() ?: return null
    if (!HEX_COLOR.matches(text)) return null
    val digits = text.substring(1).toLong(HEX_RADIX)
    return Color(if (text.length == RGB_LENGTH) digits or OPAQUE else digits)
}

/** Every field the server takes: a set color must parse, the light required ones must be set. */
internal fun BrandColors.problemRoles(): Set<Pair<BrandRole, Boolean>> = buildSet {
    for (role in BrandRole.entries) {
        for (dark in listOf(false, true)) {
            val value = get(role, dark)?.trim()
            val missing = value.isNullOrEmpty() && role.required && !dark
            if (missing || (!value.isNullOrEmpty() && parseHex(value) == null)) add(role to dark)
        }
    }
}

/**
 * The server's brand colors (owner 2026-12-18): light and dark, each field `#RRGGBB` typed or picked
 * from swatches; an empty optional field shows the default the screens use. Saving
 * ([AuthoringController.saveBrand]) rebuilds every screen on the server. Editors see the colors,
 * only admins change them.
 */
@Composable
internal fun BrandColorsScreen(
    controller: AuthoringController,
    edited: BrandColors?,
    onEdit: (BrandColors) -> Unit,
    modifier: Modifier,
) {
    val state = controller.brand
    LaunchedEffect(state) { if (state != null && edited == null) onEdit(state.colors) }
    var dark by rememberSaveable { mutableStateOf(false) }
    var picking by remember { mutableStateOf<BrandRole?>(null) }
    Column(modifier) {
        if (controller.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state == null || edited == null) return@Column
        val effective = if (dark) state.effective.dark else state.effective.light
        val problems = edited.problemRoles()
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.canEdit) {
                Text(
                    "Only an admin can change the brand colors. You can see them here.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("Light" to false, "Dark" to true).forEachIndexed { i, (label, isDark) ->
                    SegmentedButton(
                        selected = dark == isDark,
                        onClick = { dark = isDark },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                        modifier = Modifier.testTag("brand:mode:$label"),
                    ) { Text(label) }
                }
            }
            BrandPreview { role ->
                parseHex(edited.get(role, dark)) ?: parseHex(fallback(role, dark, edited, effective))
            }
            Text(
                if (dark) {
                    "Empty fields use the light color (primary, secondary) or the built-in dark default."
                } else {
                    "Empty optional fields use the built-in default."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            for (role in BrandRole.entries) {
                ColorField(
                    role = role,
                    value = edited.get(role, dark).orEmpty(),
                    placeholder = fallback(role, dark, edited, effective),
                    isError = (role to dark) in problems,
                    enabled = state.canEdit,
                    onChange = { onEdit(edited.with(role, dark, it)) },
                    onPick = { picking = role },
                )
            }
        }
        picking?.let { role ->
            SwatchDialog(
                role = role,
                optional = dark || !role.required,
                onPick = {
                    onEdit(edited.with(role, dark, it))
                    picking = null
                },
                onDismiss = { picking = null },
            )
        }
    }
}

/**
 * What an empty field means on the device: in dark mode primary and secondary fall back to the
 * light value being edited, the rest to the server's defaults ([BrandState.effective]).
 */
private fun fallback(role: BrandRole, dark: Boolean, edited: BrandColors, effective: Map<String, String>): String? {
    if (dark && (role == BrandRole.Primary || role == BrandRole.Secondary)) {
        edited.get(role, dark = false)?.takeIf { parseHex(it) != null }?.let { return it }
    }
    return effective[role.field]?.let(::shortHex)
}

/** `#FF112233` → `#112233` (the form people type). */
private fun shortHex(argb: String): String =
    if (argb.length == ARGB_LENGTH && argb.startsWith("#FF", ignoreCase = true)) "#" + argb.substring(3) else argb

@Composable
private fun ColorField(
    role: BrandRole,
    value: String,
    placeholder: String?,
    isError: Boolean,
    enabled: Boolean,
    onChange: (String) -> Unit,
    onPick: () -> Unit,
) {
    val shown = parseHex(value) ?: parseHex(placeholder)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(shown ?: Color.Transparent)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                .clickable(enabled = enabled, onClick = onPick)
                .testTag("brand:swatch:${role.field}"),
        )
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(role.label) },
            placeholder = placeholder?.let { { Text("$it (default)") } },
            isError = isError,
            enabled = enabled,
            singleLine = true,
            supportingText = if (isError) {
                { Text(if (value.isBlank()) "Required" else "Use #RRGGBB") }
            } else {
                null
            },
            modifier = Modifier.weight(1f).testTag("brand:field:${role.field}"),
        )
    }
}

/** A small screen in the colors: background, a card with text and a divider, the two accent colors. */
@Composable
private fun BrandPreview(color: (BrandRole) -> Color?) {
    val background = color(BrandRole.Background) ?: Color.White
    val surface = color(BrandRole.Surface) ?: background
    val text = color(BrandRole.Text) ?: Color.Black
    val outline = color(BrandRole.Outline) ?: Color.Gray
    val primary = color(BrandRole.Primary) ?: Color.Gray
    val secondary = color(BrandRole.Secondary) ?: primary
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .background(background)
            .padding(16.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(surface).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Card title", color = text, fontWeight = FontWeight.SemiBold)
            Text("Body text on a card.", color = text, style = MaterialTheme.typography.bodySmall)
            Box(Modifier.fillMaxWidth().height(1.dp).background(outline))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(CircleShape).background(primary).padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Button", color = onColor(primary), style = MaterialTheme.typography.labelLarge)
                }
                Box(Modifier.clip(CircleShape).background(secondary).padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text("Accent", color = onColor(secondary), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** White on dark colors, near-black on light ones (as the renderer picks `onPrimary`). */
private fun onColor(color: Color): Color = if (color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f >
    LIGHT_LUMA
) {
    Color(DARK_ON_LIGHT)
} else {
    Color.White
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchDialog(role: BrandRole, optional: Boolean, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(role.label) },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (hex in SWATCHES) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(parseHex(hex)!!)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                            .clickable { onPick(hex) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        dismissButton = if (optional) {
            { TextButton(onClick = { onPick("") }) { Text("Use default") } }
        } else {
            null
        },
    )
}

/** Material palette tones: brand accents in light and dark, plus neutrals for backgrounds and text. */
private val SWATCHES = listOf(
    "#6200EE", "#3700B3", "#BB86FC", "#03DAC6", "#018786",
    "#D32F2F", "#C2185B", "#7B1FA2", "#512DA8", "#303F9F",
    "#1976D2", "#0288D1", "#0097A7", "#00796B", "#388E3C",
    "#689F38", "#F57C00", "#E64A19", "#5D4037", "#455A64",
    "#FFFFFF", "#F5F5F5", "#E0E0E0", "#9E9E9E", "#616161",
    "#303030", "#1E1E1E", "#121212", "#000000", "#FFF8E1",
)

private const val HEX_RADIX = 16
private const val RGB_LENGTH = 7
private const val ARGB_LENGTH = 9
private const val OPAQUE = 0xFF000000L
private const val LIGHT_LUMA = 0.6f
private const val DARK_ON_LIGHT = 0xFF1C1B1F
