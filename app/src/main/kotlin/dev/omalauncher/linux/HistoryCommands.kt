package dev.omalauncher.linux

import android.Manifest
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.runtime.PhoneCalls
import dev.omalauncher.widgets.runtime.PhoneHistory
import dev.omalauncher.widgets.runtime.SmsThreads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HistoryCommands(
    private val history: PhoneHistory,
) {
    suspend fun calls(args: List<String>): PhoneAnswer =
        answer(Manifest.permission.READ_CALL_LOG, "call log") {
            val max = count(args, CALLS, PhoneCalls.MAX_CALLS)
            if (max == null) PhoneAnswer.Usage("calls: 1 to ${PhoneCalls.MAX_CALLS}") else PhoneAnswer.Ok(Lst(history.calls(max)))
        }

    suspend fun sms(args: List<String>): PhoneAnswer =
        answer(Manifest.permission.READ_SMS, "text messages") {
            when (val asked = parse(args)) {
                null -> PhoneAnswer.Usage(SMS_USAGE)
                is Asked.Conversations -> PhoneAnswer.Ok(Lst(history.conversations(asked.max)))
                is Asked.ByThread -> found(history.thread(asked.id, asked.max), "no conversation with that thread id")
                is Asked.ByNumber -> found(history.textsWith(asked.number, asked.max), "no conversation with that number (a thread id goes after the word thread)")
            }
        }

    private suspend fun answer(
        permission: String,
        what: String,
        read: () -> PhoneAnswer,
    ): PhoneAnswer {
        if (!history.declares(permission)) return PhoneAnswer.Error("the $what: not available in this build, the launcher from Google Play")
        val denied = PhoneAnswer.Denied(NOT_ALLOWED.format(what))
        if (!history.allowed(permission)) return denied
        return try {
            withContext(Dispatchers.IO) { read() }
        } catch (_: SecurityException) {
            denied
        }
    }

    private fun found(
        messages: List<Value>,
        none: String,
    ): PhoneAnswer = if (messages.isEmpty()) PhoneAnswer.Error(none) else PhoneAnswer.Ok(Lst(messages))

    private sealed interface Asked {
        class Conversations(
            val max: Int,
        ) : Asked

        class ByThread(
            val id: Long,
            val max: Int,
        ) : Asked

        class ByNumber(
            val number: String,
            val max: Int,
        ) : Asked
    }

    private fun parse(args: List<String>): Asked? {
        val first = args.firstOrNull() ?: return Asked.Conversations(CONVERSATIONS)
        return when {
            first == "thread" -> {
                val id = args.getOrNull(1)?.toLongOrNull() ?: return null
                count(args.drop(2), MESSAGES, SmsThreads.MAX)?.let { Asked.ByThread(id, it) }
            }
            first == "number" -> {
                val number = args.getOrNull(1)?.takeIf { it.any(Char::isLetterOrDigit) } ?: return null
                count(args.drop(2), MESSAGES, SmsThreads.MAX)?.let { Asked.ByNumber(number, it) }
            }
            isPhoneNumber(first) -> count(args.drop(1), MESSAGES, SmsThreads.MAX)?.let { Asked.ByNumber(first, it) }
            else -> count(args, CONVERSATIONS, SmsThreads.MAX)?.let { Asked.Conversations(it) }
        }
    }

    private fun isPhoneNumber(word: String) = word.all { it in PHONE_CHARACTERS } && word.count { it in '0'..'9' } >= SHORTEST_BARE_NUMBER

    private fun count(
        words: List<String>,
        unset: Int,
        max: Int,
    ): Int? =
        when (words.size) {
            0 -> unset
            1 -> words[0].toIntOrNull()?.takeIf { it in 1..max }
            else -> null
        }

    private companion object {
        const val CALLS = 20
        const val CONVERSATIONS = 10
        const val MESSAGES = 20
        const val SHORTEST_BARE_NUMBER = 4
        const val PHONE_CHARACTERS = "0123456789+() ./-"
        const val SMS_USAGE = "sms [count], sms <number> [count], sms number <number> [count] or sms thread <id> [count]; a count is 1 to ${SmsThreads.MAX}"
    }
}
