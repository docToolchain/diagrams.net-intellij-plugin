package de.docs_as_co.intellij.plugin.drawio.editor

import junit.framework.TestCase

/**
 * diagrams.net 33 writes adaptive colors as CSS light-dark(). Renderers without support for it fail:
 * ImageMagick's SVG renderer aborts with "unrecognized color light-dark(...)". Saved SVGs are always light
 * (color-scheme: light), so the light value is all a renderer needs.
 */
class SvgColorsTest : TestCase() {

    fun testReplacesLightDarkByTheLightValue() {
        assertEquals(
            """<rect fill="#dae8fc" style="fill: rgb(218, 232, 252); stroke: #6c8ebf;"/>""",
            SvgColors.lightOnly("""<rect fill="#dae8fc" style="fill: light-dark(rgb(218, 232, 252), rgb(29, 41, 59)); stroke: light-dark(#6c8ebf, #5c79a3);"/>"""),
        )
    }

    fun testHandlesNestedFunctionsInBothValues() {
        assertEquals(
            "<style>--ge-adaptive-bg: var(--ge-light-color, #ffffff);</style>",
            SvgColors.lightOnly("<style>--ge-adaptive-bg: light-dark(var(--ge-light-color, #ffffff), var(--ge-dark-color, #121212));</style>"),
        )
        assertEquals("""<g style="color: #000000;"/>""", SvgColors.lightOnly("""<g style="color: light-dark(#000000, var(--ge-light-color, #ffffff));"/>"""))
    }

    /** Only colors in style attributes and style elements change, never labels or the embedded diagram. */
    fun testKeepsLightDarkInTextAndDiagramData() {
        val svg = """<svg content="&lt;mxfile&gt;&lt;diagram name=&quot;light-dark(#fff, #000)&quot;/&gt;&lt;/mxfile&gt;">""" +
            """<text>light-dark(#fff, #000)</text><foreignObject><div>light-dark(#fff, #000)</div></foreignObject></svg>"""
        assertEquals(svg, SvgColors.lightOnly(svg))
    }

    fun testReplacesInStyleElements() {
        assertEquals(
            "<style>@supports (color: #000) { .a { --bg: #fff; } }</style><text>light-dark(#1, #2)</text>",
            SvgColors.lightOnly("<style>@supports (color: light-dark(#000, #fff)) { .a { --bg: light-dark(#fff, #121212); } }</style><text>light-dark(#1, #2)</text>"),
        )
    }

    fun testLeavesOtherContentAndBrokenValuesAlone() {
        val svg = """<svg content="&lt;mxfile&gt;"><text>light-dark is a word</text><g style="fill: light-dark(#fff"/></svg>"""
        assertEquals(svg, SvgColors.lightOnly(svg))
    }
}
