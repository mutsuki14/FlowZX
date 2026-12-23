package com.flowzx.android.i18n

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/** 各语言的键与占位符必须一致：缺键会显示英文，占位符不符会在运行时崩溃。 */
class StringsTest {
    private fun load(dir: String): Map<String, List<String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$dir/strings.xml"))
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .filter { it.getAttribute("translatable") != "false" }
            .associate { e -> e.getAttribute("name") to Regex("%\\d\\\$s").findAll(e.textContent).map { it.value }.sorted().toList() }
    }

    @Test
    fun localesMatch() {
        val base = load("values")
        for (dir in listOf("values-zh", "values-b+zh+Hant", "values-ru", "values-fa")) assertEquals(dir, base, load(dir))
    }
}
