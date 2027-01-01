package dev.omalauncher.widgets.runtime

import android.Manifest
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import androidx.annotation.WorkerThread
import dev.omalauncher.system.declares
import dev.omalauncher.system.hasPermission
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool

interface PhoneHistory {
    fun declares(permission: String): Boolean

    fun allowed(permission: String): Boolean

    @WorkerThread
    fun calls(max: Int): List<Value>

    @WorkerThread
    fun conversations(max: Int): List<Value>

    @WorkerThread
    fun thread(
        id: Long,
        max: Int,
    ): List<Value>

    @WorkerThread
    fun textsWith(
        number: String,
        max: Int,
    ): List<Value>
}

class AndroidPhoneHistory(
    private val context: Context,
) : PhoneHistory {
    override fun declares(permission: String) = context.declares(permission)

    override fun allowed(permission: String) = context.hasPermission(permission)

    override fun calls(max: Int): List<Value> {
        val uri = CallLog.Calls.CONTENT_URI.buildUpon().appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, max.toString()).build()
        val contacts = allowed(Manifest.permission.READ_CONTACTS)
        val names = contactNames()
        val out = ArrayList<Value>()
        query(uri, CALL_COLUMNS, null, null, "${CallLog.Calls.DATE} DESC") { c ->
            while (out.size < max && c.moveToNext()) {
                val number = c.getString(0).orEmpty()
                out +=
                    HistoryJson.call(
                        name = names(number).ifBlank { if (contacts) c.getString(1).orEmpty() else "" },
                        number = number,
                        type = c.getInt(2),
                        time = c.getLong(3),
                        duration = c.getLong(4),
                    )
            }
        }
        return out
    }

    override fun conversations(max: Int): List<Value> {
        val names = contactNames()
        val threads = HashSet<String>()
        val out = ArrayList<Value>()
        query(Telephony.Sms.CONTENT_URI, SmsRows.COLUMNS, SmsRows.NO_DRAFTS, null, SmsRows.NEWEST_FIRST) { c ->
            while (out.size < max && c.moveToNext()) {
                if (!threads.add(SmsRows.thread(c))) continue
                val newest = SmsRows.read(c)
                out += HistoryJson.conversation(newest.copy(name = names(newest.address)))
            }
        }
        return out
    }

    override fun thread(
        id: Long,
        max: Int,
    ): List<Value> = texts("${Telephony.Sms.THREAD_ID} = ?", arrayOf(id.toString()), max)

    override fun textsWith(
        number: String,
        max: Int,
    ): List<Value> {
        val seen = HashSet<String>()
        query(Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS), SmsRows.NO_DRAFTS, null, null) { c ->
            while (c.moveToNext()) c.getString(0)?.let(seen::add)
        }
        val addresses = seen.filter { SmsNumbers.same(it, number) }
        if (addresses.isEmpty()) return emptyList()
        return texts("${Telephony.Sms.ADDRESS} IN (${addresses.joinToString { "?" }})", addresses.toTypedArray(), max)
    }

    private fun texts(
        where: String,
        args: Array<String>,
        max: Int,
    ): List<Value> {
        val names = contactNames()
        val out = ArrayList<Value>()
        query(Telephony.Sms.CONTENT_URI, SmsRows.COLUMNS, "${SmsRows.NO_DRAFTS} AND $where", args, SmsRows.NEWEST_FIRST) { c ->
            while (out.size < max && c.moveToNext()) {
                val message = SmsRows.read(c)
                out += HistoryJson.message(message.copy(name = names(message.address)))
            }
        }
        return out
    }

    private fun query(
        uri: Uri,
        columns: Array<String>,
        where: String?,
        args: Array<String>?,
        order: String?,
        read: (Cursor) -> Unit,
    ) {
        val cursor = context.contentResolver.query(uri, columns, where, args, order) ?: error("Android didn't answer")
        cursor.use(read)
    }

    private fun contactNames(): (String) -> String {
        if (!allowed(Manifest.permission.READ_CONTACTS)) return { "" }
        val known = HashMap<String, String>()
        return { number -> known.getOrPut(number) { contactName(number) } }
    }

    private fun contactName(number: String): String {
        if (number.none(Char::isDigit) || number.any(Char::isLetter)) return ""
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return runCatching {
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull().orEmpty()
    }

    private companion object {
        val CALL_COLUMNS = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION)
    }
}

internal object HistoryJson {
    private val CALL_TYPES =
        mapOf(
            CallLog.Calls.INCOMING_TYPE to "incoming",
            CallLog.Calls.OUTGOING_TYPE to "outgoing",
            CallLog.Calls.MISSED_TYPE to "missed",
            CallLog.Calls.VOICEMAIL_TYPE to "voicemail",
            CallLog.Calls.REJECTED_TYPE to "rejected",
            CallLog.Calls.BLOCKED_TYPE to "blocked",
            CallLog.Calls.ANSWERED_EXTERNALLY_TYPE to "answeredElsewhere",
        )

    fun call(
        name: String,
        number: String,
        type: Int,
        time: Long,
        duration: Long,
    ): Value =
        Obj(
            mapOf(
                "name" to orNull(name),
                "number" to orNull(number),
                "type" to Str(CALL_TYPES[type] ?: "unknown"),
                "time" to Num(time / 1000.0),
                "duration" to Num(duration.toDouble()),
            ),
        )

    fun conversation(newest: SmsMessage): Value =
        Obj(
            mapOf(
                "thread" to Str(newest.thread),
                "name" to orNull(newest.name),
                "number" to orNull(newest.address),
                "text" to Str(newest.text),
                "time" to Num(newest.time / 1000.0),
                "outgoing" to bool(newest.outgoing),
            ),
        )

    fun message(message: SmsMessage): Value =
        Obj(
            mapOf(
                "id" to Str(message.id),
                "thread" to Str(message.thread),
                "name" to orNull(message.name),
                "number" to orNull(message.address),
                "text" to Str(message.text),
                "time" to Num(message.time / 1000.0),
                "outgoing" to bool(message.outgoing),
                "failed" to bool(message.failed),
                "read" to bool(message.read),
            ),
        )

    private fun orNull(text: String): Value = if (text.isBlank()) Null else Str(text)
}

internal object SmsNumbers {
    private const val SHORTEST_FULL_NUMBER = 8

    fun same(
        a: String,
        b: String,
    ): Boolean {
        if (a.any(Char::isLetter) || b.any(Char::isLetter)) return a.trim().equals(b.trim(), ignoreCase = true)
        val x = PhoneCalls.dialable(a)
        val y = PhoneCalls.dialable(b)
        if (x == y) return x.isNotEmpty()
        if (x.startsWith("+") && y.startsWith("+")) return false
        val (shorter, longer) = listOf(x, y).map { it.trimStart('+', '0') }.sortedBy { it.length }
        return shorter.length >= SHORTEST_FULL_NUMBER && longer.endsWith(shorter)
    }
}
