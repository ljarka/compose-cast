package io.composecast.protocol

/**
 * With narrower pages the last one, which ends at the right edge, is less than half a page after the one
 * before it, so the carousel would never come to rest on it.
 */
private const val MIN_PAGE_FRACTION = 0.7f

/** What is wrong with [carousel] itself; its pages' content is checked like any other components. */
internal fun carouselProblems(carousel: Component.Carousel, at: String): List<String> = buildList {
    if (!(carousel.pageFraction in MIN_PAGE_FRACTION..1f)) {
        add("$at.pageFraction: must be in $MIN_PAGE_FRACTION..1, was ${carousel.pageFraction}")
    }
    if (carousel.spacing < 0) add("$at.spacing: must be >= 0, was ${carousel.spacing}")
    carousel.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
    addAll(conditionalPageProblems(carousel.children, "$at.children"))
}

/**
 * The resting places and the dots of a carousel are counted on the server, so a page that the device
 * shows or hides would leave a gap in them (ADR 0071).
 */
private fun conditionalPageProblems(pages: List<Component>, at: String): List<String> =
    pages.flatMapIndexed { i, page ->
        val path = "$at[$i]"
        val items = (page as? Component.Repeat)?.items
        when {
            page is Component.Repeat && items is RepeatItems.Path && items.path.startsWith("${Roots.HOST}.") ->
                listOf("$path.items: a carousel cannot page through a host list; use a row with \"scroll\"")
            page is Component.Repeat ->
                conditionalPageProblems(page.template, "$path.template") +
                    conditionalPageProblems(page.empty, "$path.empty")
            page.modifier.showIf != null || page.modifier.visibility != null ->
                listOf("$path.modifier: a carousel page cannot use showIf or visibility; put them inside the page")
            else -> emptyList()
        }
    }
