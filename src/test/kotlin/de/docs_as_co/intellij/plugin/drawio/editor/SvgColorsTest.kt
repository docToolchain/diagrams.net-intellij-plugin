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
            "--ge-adaptive-bg: var(--ge-light-color, #ffffff);",
            SvgColors.lightOnly("--ge-adaptive-bg: light-dark(var(--ge-light-color, #ffffff), var(--ge-dark-color, #121212));"),
        )
        assertEquals("color: #000000;", SvgColors.lightOnly("color: light-dark(#000000, var(--ge-light-color, #ffffff));"))
    }

    fun testLeavesOtherContentAndBrokenValuesAlone() {
        val svg = """<svg content="&lt;mxfile&gt;"><text>light-dark is a word</text><g style="fill: light-dark(#fff"/></svg>"""
        assertEquals(svg, SvgColors.lightOnly(svg))
    }
}
