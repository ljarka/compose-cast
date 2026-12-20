@file:Suppress("MatchingDeclarationName")

package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.server.sdk.BrandTheme
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The brand's colors, light and dark, for the Preview app's "Brand colors" screen (owner
 * 2026-12-18). The same rules as the panel's settings form: every editor may look, only admins may
 * change them, and saving rebuilds every screen ([ScreenPublishing.publishBrand]). The name, font
 * and home screen stay as they are. Optional colors are null = the built-in default.
 */
@Serializable
internal data class BrandColors(
    val primaryColor: String = "",
    val secondaryColor: String = "",
    val backgroundColor: String = "",
    val surfaceColor: String? = null,
    val textColor: String? = null,
    val outlineColor: String? = null,
    val darkPrimaryColor: String? = null,
    val darkSecondaryColor: String? = null,
    val darkBackgroundColor: String? = null,
    val darkSurfaceColor: String? = null,
    val darkTextColor: String? = null,
    val darkOutlineColor: String? = null,
) {
    fun applyTo(brand: BrandConfig): BrandConfig = brand.copy(
        primaryColor = primaryColor.trim(),
        secondaryColor = secondaryColor.trim(),
        backgroundColor = backgroundColor.trim(),
        surfaceColor = surfaceColor.optional(),
        textColor = textColor.optional(),
        outlineColor = outlineColor.optional(),
        darkPrimaryColor = darkPrimaryColor.optional(),
        darkSecondaryColor = darkSecondaryColor.optional(),
        darkBackgroundColor = darkBackgroundColor.optional(),
        darkSurfaceColor = darkSurfaceColor.optional(),
        darkTextColor = darkTextColor.optional(),
        darkOutlineColor = darkOutlineColor.optional(),
    )

    companion object {
        fun of(brand: BrandConfig) = BrandColors(
            brand.primaryColor,
            brand.secondaryColor,
            brand.backgroundColor,
            brand.surfaceColor,
            brand.textColor,
            brand.outlineColor,
            brand.darkPrimaryColor,
            brand.darkSecondaryColor,
            brand.darkBackgroundColor,
            brand.darkSurfaceColor,
            brand.darkTextColor,
            brand.darkOutlineColor,
        )

        private fun String?.optional(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
    }
}

/**
 * `{colors: {…}, effective: {light: {…}, dark: {…}}, canEdit}`: `effective` = what screens are drawn
 * with (the defaults for unset colors, [BrandTheme]); `canEdit` is false for editors.
 */
internal fun ApplicationCall.brandColorsState(deps: MobileAppApi): JsonObject = buildJsonObject {
    val brand = currentBrand(deps.settings)
    put("colors", Json.encodeToJsonElement(BrandColors.serializer(), BrandColors.of(brand)))
    val theme = BrandTheme.of(brand)
    put(
        "effective",
        buildJsonObject {
            put("light", JsonObject(theme.light.mapValues { JsonPrimitive(it.value) }))
            put("dark", JsonObject(theme.dark.mapValues { JsonPrimitive(it.value) }))
        },
    )
    put("canEdit", effectiveAppRole(adminUser, deps.apps, deps.slug) == Role.ADMIN)
}

internal suspend fun ApplicationCall.saveBrandColors(deps: MobileAppApi) {
    if (effectiveAppRole(adminUser, deps.apps, deps.slug) != Role.ADMIN) {
        return error(HttpStatusCode.Forbidden, "needs_admin", "Only an admin can change the brand colors.")
    }
    val req = decode(BrandColors.serializer()) ?: return
    val brand = req.applyTo(currentBrand(deps.settings))
    val problems = brand.problems()
    if (problems.isNotEmpty()) return error(HttpStatusCode.UnprocessableEntity, "invalid", problems.joinToString("\n"))
    try {
        deps.publishing.publishBrand(Json.encodeToString(BrandConfig.serializer(), brand))
    } catch (e: PublishException) {
        return error(HttpStatusCode.UnprocessableEntity, "publish_failed", "Not saved, nothing changed: ${e.message}")
    }
    respondJson(brandColorsState(deps))
}
