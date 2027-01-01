package dev.omalauncher.widgets.runtime

import android.provider.CallLog
import dev.omalauncher.widgets.lang.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneHistoryTest {
    private val text = SmsMessage("9031", "17", "+4915123456789", "Running \"late\"\n10 min", 1_798_636_187_000, outgoing = false, failed = false, read = true, name = "Ada")

    @Test fun aCallSaysWhoWhenAndHowLong() {
        assertEquals(
            """{"name":"Ada","number":"+4915123456789","type":"incoming","time":1798636187,"duration":312}""",
            Json.write(HistoryJson.call("Ada", "+4915123456789", CallLog.Calls.INCOMING_TYPE, 1_798_636_187_000, 312)),
        )
    }

    @Test fun unknownNamesNumbersAndTypesAreSaid() {
        assertEquals(
            """{"name":null,"number":null,"type":"unknown","time":1,"duration":0}""",
            Json.write(HistoryJson.call("", "", 99, 1_000, 0)),
        )
    }

    @Test fun aConversationHasItsLastMessage() {
        assertEquals(
            """{"thread":"17","name":"Ada","number":"+4915123456789","text":"Running \"late\"\n10 min","time":1798636187,"outgoing":false}""",
            Json.write(HistoryJson.conversation(text)),
        )
    }

    @Test fun aMessageWithoutAContactHasANullName() {
        assertEquals(
            """{"id":"9031","thread":"17","name":null,"number":"+4915123456789","text":"Hi","time":1798636187,"outgoing":false,"failed":false,"read":true}""",
            Json.write(HistoryJson.message(text.copy(name = "", text = "Hi"))),
        )
    }

    @Test fun aNumberMatchesHoweverItIsWritten() {
        for (written in listOf("+49 151 2345 6789", "0049 151 23456789", "0151 23456789", "15123456789")) {
            assertTrue(written, SmsNumbers.same("+4915123456789", written))
        }
        assertTrue(SmsNumbers.same("+12125550123", "(212) 555-0123"))
        assertTrue(SmsNumbers.same("DHL", "dhl"))
    }

    @Test fun shortCodesAndOtherAreaCodesDoNotMatch() {
        assertTrue(SmsNumbers.same("12345", "12345"))
        assertFalse(SmsNumbers.same("12345", "+4915100012345"))
        assertFalse(SmsNumbers.same("12345", "112345"))
        assertFalse(SmsNumbers.same("+12125550123", "3125550123"))
        assertFalse(SmsNumbers.same("+12125550123", "+442125550123"))
        assertFalse(SmsNumbers.same("DHL2024", "2024"))
    }
}
