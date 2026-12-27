package io.github.jiraiya_hh.epiinfosieben.collect

import org.junit.Assert.assertEquals
import org.junit.Test
import org.odk.collect.shared.TempFiles

class FirstAnswersTest {
    private val file = TempFiles.createTempFile("record", ".xml")

    private fun answers(xml: String): List<String> {
        file.writeText(xml)
        return firstAnswers(file, 2)
    }

    @Test
    fun `takes the first answers and skips empty ones and notes`() {
        val xml = """<data id="f" xmlns:orx="x"><orx:meta><orx:instanceID>uuid:1</orx:instanceID>
            </orx:meta><page><CaseID>101</CaseID><Age/><Sex>Female</Sex></page><Ill>Yes</Ill></data>"""
        assertEquals(listOf("101", "Female"), answers(xml))
    }

    @Test
    fun `an empty or damaged record has no answers`() {
        assertEquals(emptyList<String>(), answers("<data><Age/></data>"))
        assertEquals(emptyList<String>(), answers("<data><Age>"))
    }
}
