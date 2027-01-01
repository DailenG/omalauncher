package dev.omalauncher.linux

import android.Manifest
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.runtime.PhoneHistory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryCommandsTest {
    private class FakeHistory(
        private val declared: Boolean = true,
        private val granted: Set<String> = setOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_SMS),
        private val rows: List<Value> = listOf(Str("row")),
        private val revoked: Boolean = false,
    ) : PhoneHistory {
        val reads = ArrayList<String>()

        private fun read(what: String): List<Value> {
            reads += what
            if (revoked) throw SecurityException()
            return rows
        }

        override fun declares(permission: String) = declared

        override fun allowed(permission: String) = permission in granted

        override fun calls(max: Int) = read("calls $max")

        override fun conversations(max: Int) = read("conversations $max")

        override fun thread(
            id: Long,
            max: Int,
        ) = read("thread $id $max")

        override fun textsWith(
            number: String,
            max: Int,
        ) = read("number $number $max")
    }

    private fun run(
        history: PhoneHistory,
        words: String,
    ): String =
        runBlocking {
            val args = words.split(' ')
            val commands = HistoryCommands(history)
            (if (args[0] == "calls") commands.calls(args.drop(1)) else commands.sms(args.drop(1))).text
        }

    @Test fun thePlayBuildReadsNothingEvenWhenGranted() {
        val history = FakeHistory(declared = false)
        for (words in listOf("calls", "sms", "sms thread 7", "sms 12345")) {
            val answer = run(history, words)
            assertTrue(answer, answer.startsWith("error: ") && "not available in this build" in answer)
        }
        assertEquals(emptyList<String>(), history.reads)
    }

    @Test fun eachCommandNeedsItsOwnPermission() {
        val callsOnly = FakeHistory(granted = setOf(Manifest.permission.READ_CALL_LOG))
        assertEquals("denied: " + NOT_ALLOWED.format("text messages"), run(callsOnly, "sms"))
        assertEquals("ok\n[\"row\"]", run(callsOnly, "calls"))
        val textsOnly = FakeHistory(granted = setOf(Manifest.permission.READ_SMS))
        assertEquals("denied: " + NOT_ALLOWED.format("call log"), run(textsOnly, "calls"))
        assertEquals("ok\n[\"row\"]", run(textsOnly, "sms"))
        assertEquals(listOf("calls 20"), callsOnly.reads)
        assertEquals(listOf("conversations 10"), textsOnly.reads)
    }

    @Test fun aPermissionTakenBackWhileReadingIsDenied() {
        assertEquals("denied: " + NOT_ALLOWED.format("call log"), run(FakeHistory(revoked = true), "calls"))
    }

    @Test fun wordsPickWhatIsRead() {
        val expected =
            mapOf(
                "calls 500" to "calls 500",
                "sms 200" to "conversations 200",
                "sms 12345" to "number 12345 20",
                "sms +4915123456789 5" to "number +4915123456789 5",
                "sms number 611" to "number 611 20",
                "sms number DHL 3" to "number DHL 3",
                "sms thread 12345" to "thread 12345 20",
                "sms thread 7 200" to "thread 7 200",
            )
        for ((words, read) in expected) {
            val history = FakeHistory()
            run(history, words)
            assertEquals(words, listOf(read), history.reads)
        }
    }

    @Test fun wrongWordsReadNothing() {
        val history = FakeHistory()
        for (words in listOf("calls 0", "calls 501", "calls x", "calls 5 5", "sms 0", "sms 611", "sms 150 20", "sms DHL", "sms 12345 201", "sms thread", "sms thread x", "sms number", "sms number +")) {
            val answer = run(history, words)
            assertTrue("$words: $answer", answer.startsWith("usage: "))
        }
        assertEquals(emptyList<String>(), history.reads)
    }

    @Test fun noHistoryIsAnEmptyListButAMissingConversationIsAnError() {
        val history = FakeHistory(rows = emptyList())
        assertEquals("ok\n[]", run(history, "calls"))
        assertEquals("ok\n[]", run(history, "sms"))
        for (words in listOf("sms thread 7", "sms 12345")) {
            val answer = run(history, words)
            assertTrue(answer, answer.startsWith("error: no conversation with that "))
        }
    }
}
