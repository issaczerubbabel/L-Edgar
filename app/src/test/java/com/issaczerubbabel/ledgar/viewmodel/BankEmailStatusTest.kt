package com.issaczerubbabel.ledgar.viewmodel

import com.issaczerubbabel.ledgar.data.preferences.SeenLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class BankEmailStatusTest {

    private val zone = ZoneId.of("Asia/Kolkata")

    @Test
    fun beforeTheFirstEmailItPointsAtTheFilter() {
        assertEquals("None yet, check your Gmail filter", bankEmailStatus(null, zone))
    }

    @Test
    fun afterOneItSaysWhen() {
        val at = ZonedDateTime.of(2026, 11, 28, 15, 47, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals("Last bank email read: 28 Nov, 3:47 PM", bankEmailStatus(at, zone))
    }

    @Test
    fun anotherLabelIsOfferedOnlyWhileNothingIsReadUnderTheUsersOwn() {
        val day = 24 * 60 * 60 * 1000L
        val seen = SeenLabel("HDFC", at = 10 * day)

        assertEquals("HDFC", wrongLabel(seen, lastReadAt = null, label = "Bank alerts"))
        assertEquals("the filter's label was renamed since", "HDFC", wrongLabel(seen, lastReadAt = 5 * day, label = "Bank alerts"))
        assertNull("both labels notify for one email", wrongLabel(seen, lastReadAt = 10 * day - 1_000, label = "Bank alerts"))
        assertNull("read under the user's label afterwards", wrongLabel(seen, lastReadAt = 11 * day, label = "Bank alerts"))
        assertNull("already picked", wrongLabel(seen, lastReadAt = null, label = "hdfc"))
        assertNull(wrongLabel(null, lastReadAt = null, label = "Bank alerts"))
    }
}
