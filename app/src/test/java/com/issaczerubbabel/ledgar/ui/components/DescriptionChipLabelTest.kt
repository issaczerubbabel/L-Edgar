package com.issaczerubbabel.ledgar.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class DescriptionChipLabelTest {

    @Test
    fun theDescriptionLeadsAndRemarksAloneAreStillMentioned() {
        assertEquals("Description", descriptionChipLabel("", " "))
        assertEquals("Remarks added", descriptionChipLabel(" ", "Crisp, go again"))
        assertEquals("Masala dosa", descriptionChipLabel("Masala dosa", "Crisp, go again"))
    }
}
