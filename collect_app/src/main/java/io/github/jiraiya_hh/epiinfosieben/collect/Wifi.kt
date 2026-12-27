package io.github.jiraiya_hh.epiinfosieben.collect

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Base64
import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** What the base answered to a file with records. */
class Answer(val receipt: ByteArray?, val notes: List<String>)

/** Nobody answered at the base's address. Nothing is lost. */
class NotThere(message: String) : CannotDo(message)

/**
 * The base on the same Wi-Fi. Its code gives the address, with a secret word in it. The form and
 * the locked records go this way as the same files that a messenger would carry.
 */
class Wifi(private val context: Context) {
    private val places = context.getSharedPreferences("sieben_places", Context.MODE_PRIVATE)

    fun place(form: String): String? = places.getString(form, null)

    fun keep(form: String, place: String) = places.edit().putString(form, place).apply()

    /** Whether this base is receiving at this address now. */
    fun answers(place: String): Boolean = try {
        ask(place) { it.responseCode == HttpURLConnection.HTTP_OK }
    } catch (e: NotThere) {
        Timber.w(e)
        false
    }

    /** The form's file. */
    fun form(place: String): ByteArray = ask("${place}form.sieben") { answer(it) }

    fun send(place: String, file: File): Answer = ask("${place}records.sieben") { connection ->
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(file.length())
        connection.setRequestProperty("Content-Type", "application/octet-stream")
        connection.outputStream.use { out -> file.inputStream().use { it.copyTo(out) } }
        read(answer(connection))
    }

    /**
     * A Wi-Fi without internet is not the way Android would choose by itself: it would look for
     * the base over mobile data. So each Wi-Fi is tried first, then the way Android chooses.
     */
    private fun <T> ask(address: String, work: (HttpURLConnection) -> T): T {
        val url = URL(address)
        for (wifi in wifis() + null) {
            val connection = wifi?.openConnection(url) ?: url.openConnection()
            try {
                return use(connection as HttpURLConnection, work)
            } catch (e: IOException) {
                Timber.w(e)
            }
        }
        throw NotThere(context.getString(TEXT.sieben_not_there))
    }

    private fun <T> use(connection: HttpURLConnection, work: (HttpURLConnection) -> T): T {
        try {
            connection.connectTimeout = PATIENCE_TO_FIND
            connection.readTimeout = PATIENCE_FOR_ANSWER
            return work(connection)
        } finally {
            connection.disconnect()
        }
    }

    // the list that is not deprecated needs a callback, for one look at it
    @Suppress("DEPRECATION")
    private fun wifis(): List<android.net.Network> {
        val networks = context.getSystemService(ConnectivityManager::class.java)
        return networks.allNetworks.filter {
            networks.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    /** The bytes of a good answer; of a refusal, the reason. */
    private fun answer(connection: HttpURLConnection): ByteArray {
        if (connection.responseCode < 300) return connection.inputStream.use { it.readBytes() }
        val text = connection.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()
        val why = try {
            JSONObject(text).getString("error")
        } catch (e: JSONException) {
            Timber.w(e)
            text
        }
        throw CannotDo("${context.getString(TEXT.sieben_refused)} $why".trim())
    }

    private fun read(answer: ByteArray): Answer {
        try {
            val json = JSONObject(answer.decodeToString())
            val notes = json.getJSONArray("notes")
            return Answer(
                if (json.isNull("receipt")) null else Base64.decode(json.getString("receipt"), Base64.DEFAULT),
                (0 until notes.length()).map { notes.getString(it) }
            )
        } catch (e: JSONException) {
            // something else answers at this address
            Timber.w(e)
            throw NotThere(context.getString(TEXT.sieben_not_there))
        }
    }

    companion object {
        private const val PATIENCE_TO_FIND = 5_000
        private const val PATIENCE_FOR_ANSWER = 60_000

        private val CODE = Regex("(?:http|sieben)://([A-Za-z0-9.:\\[\\]-]+)(/f/[0-9a-z]+)/?")

        /** The base's address in a scanned code; null when it is another code. */
        fun read(code: String): String? =
            CODE.matchEntire(code.trim())?.let { "http://${it.groupValues[1]}${it.groupValues[2]}/" }
    }
}
