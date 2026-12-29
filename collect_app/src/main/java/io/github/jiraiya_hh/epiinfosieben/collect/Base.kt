package io.github.jiraiya_hh.epiinfosieben.collect

import android.content.Context
import android.database.sqlite.SQLiteFullException
import android.net.Uri
import android.text.format.DateUtils
import io.github.jiraiya_hh.epiinfosieben.link.Native
import org.json.JSONObject
import org.odk.collect.android.external.InstancesContract
import org.odk.collect.android.injection.DaggerUtils
import org.odk.collect.android.instancemanagement.isDraft
import org.odk.collect.android.instancemanagement.send.InstanceUploadResult
import org.odk.collect.forms.instances.Instance
import org.odk.collect.projects.ProjectConfigurationResult
import org.odk.collect.shared.files.FileExt.saveToFile
import org.w3c.dom.Node
import org.xml.sax.SAXException
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** A form from the base, and how many of its records are where. */
data class SiebenForm(
    val id: String,
    val title: String,
    /** Where the Rust part gives this form and takes its records. */
    val url: String,
    /** Of this version of the form; ODK's part finds it by this. */
    val hash: String,
    /** The person or place, which the base sees; asked once. */
    val name: String,
    /** Can still be corrected. */
    val drafts: Int,
    /** Closed, but not yet in the care of the Rust part: sending was cut short. */
    val closed: Int,
    /** Locked in a file, but the base has not confirmed them. */
    val noReceipt: Int,
    val arrived: Int,
    /** The base showed its code: records can go to it over the same Wi-Fi. */
    val wifi: Boolean,
    /** Why this form cannot be used; empty when all is well. */
    val wrong: String
)

/** What a file from the base was. */
sealed class FromBase {
    data class Form(val form: SiebenForm) : FromBase()
    data class Receipt(val title: String, val records: Int) : FromBase()
}

/** A record that can be corrected, and words by which the person knows it. */
data class Draft(val uri: Uri, val words: String)

/** How far the records came on their way to a file. [why]: of those not handed over. */
data class Closed(val ready: Int, val needCheck: Int, val notHandedOver: Int, val why: String)

/** What came of sending over the Wi-Fi. [left]: records the base did not take, [notes] why. */
data class Delivered(val arrived: Int, val left: Int, val notes: List<String>)

/** Said to the person as it is. */
open class CannotDo(message: String) : Exception(message)

/**
 * Brings together ODK's part, which fills in and keeps the records, and the Rust part, which
 * locks them for the base and reads its receipts. Everything here takes time: not for the main
 * thread.
 */
class Base(private val context: Context) {
    private val odk = DaggerUtils.getComponent(context)
    private val wifi = Wifi(context)
    private val project by lazy { odk.currentProjectProvider().requireCurrentProject().uuid }

    /** The Rust part listens inside the phone while the app runs. Again: does nothing. */
    fun listen() {
        val wrong = Native.serve(File(context.filesDir, "forms").path)
        if (wrong.isNotEmpty() && !Native.serving()) throw CannotDo(wrong)
    }

    fun forms(): List<SiebenForm> {
        // Without the address nothing can be sent, but the records can be seen. Send says it.
        Native.serve(File(context.filesDir, "forms").path)
        val answer = said(Native.forms())
        val list = answer.getJSONArray("forms")
        return (0 until list.length()).map { form(list.getJSONObject(it)) }
    }

    private fun form(json: JSONObject): SiebenForm {
        val id = json.getString("id")
        val (drafts, closed) = notHandedOver(id).partition { it.isDraft() }
        return SiebenForm(
            id = id,
            title = json.optString("title", id),
            url = json.optString("url"),
            hash = json.optString("hash"),
            name = json.optString("name"),
            drafts = drafts.size,
            closed = closed.size,
            noReceipt = json.optInt("waiting"),
            arrived = json.optInt("arrived"),
            wifi = wifi.place(id) != null,
            wrong = json.optString("wrong")
        )
    }

    private fun notHandedOver(form: String): List<Instance> =
        odk.instancesRepositoryProvider().create(project).allNotDeleted
            .filter { it.formId == form && it.status != Instance.STATUS_SUBMITTED }

    /** The newest first. */
    fun drafts(form: SiebenForm): List<Draft> =
        notHandedOver(form.id).filter { it.isDraft() }
            .sortedByDescending { it.lastStatusChangeDate }
            .map { Draft(InstancesContract.getUri(project, it.dbId), words(it)) }

    /** The first two answers and the time, as "101, Female (Dec 27, 4:40 PM)". */
    private fun words(record: Instance): String {
        val answers = firstAnswers(File(record.instanceFilePath), 2)
        val time = DateUtils.formatDateTime(
            context,
            record.lastStatusChangeDate,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL
        )
        return if (answers.isEmpty()) time else "${answers.joinToString()} ($time)"
    }

    /** Open a file from the base: a form, or a receipt. */
    fun open(file: Uri): FromBase = open { read(file) }

    /** The code of a base on the same Wi-Fi: take its form, and remember where the base is. */
    fun scan(code: String): FromBase {
        val place = Wifi.read(code) ?: throw CannotDo(context.getString(TEXT.sieben_other_code))
        val opened = open { wifi.form(place) }
        // only now: a form that names another base than before was refused
        if (opened !is FromBase.Form) return opened
        wifi.keep(opened.form.id, place)
        return FromBase.Form(opened.form.copy(wifi = true))
    }

    private fun open(file: () -> ByteArray): FromBase {
        listen()
        val answer = said(Native.open(file()))
        if (answer.has("arrived")) {
            return FromBase.Receipt(answer.getString("title"), answer.getInt("arrived"))
        }
        val form = forms().first { it.id == answer.getString("form") }
        blankForm(form)
        return FromBase.Form(form)
    }

    private fun read(file: Uri): ByteArray {
        try {
            val bytes = context.contentResolver.openInputStream(file)?.use { input ->
                input.readBytesUpTo(LARGEST)
            }
            return bytes ?: throw CannotDo(context.getString(TEXT.sieben_no_file))
        } catch (e: IOException) {
            throw CannotDo("${context.getString(TEXT.sieben_no_file)} ${e.message}")
        } catch (e: SecurityException) {
            throw CannotDo("${context.getString(TEXT.sieben_no_file)} ${e.message}")
        }
    }

    /** ODK's number for the blank form; it gets the form first when it does not have it. */
    fun blankForm(form: SiebenForm): Long {
        val forms = odk.formsRepositoryProvider().create(project)
        forms.getOneByMd5Hash(form.hash)?.takeIf { !it.isDeleted }?.let { return it.dbId }

        listen()
        val dir = File(odk.projectDependencyModuleFactory().create(project).formsDir)
        val safe = form.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val xml = fetch("${form.url}/form.xml")
        written { File(dir, "${safe}_${form.hash.take(8)}.xml").saveToFile(xml.inputStream()) }
        odk.formsDataService().refresh(project)
        return forms.getOneByMd5Hash(form.hash)?.dbId
            ?: throw CannotDo(context.getString(TEXT.sieben_bad_form))
    }

    private fun fetch(address: String): ByteArray {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            return connection.inputStream.use { it.readBytes() }
        } catch (e: IOException) {
            throw CannotDo("${context.getString(TEXT.sieben_bad_form)} ${e.message}")
        } finally {
            connection.disconnect()
        }
    }

    private fun noRoom(why: Exception): CannotDo {
        Timber.w(why)
        return CannotDo(context.getString(TEXT.sieben_no_room))
    }

    private fun <T> written(job: () -> T): T {
        try {
            return job()
        } catch (e: IOException) {
            throw noRoom(e)
        } catch (e: SQLiteFullException) {
            throw noRoom(e)
        }
    }

    /**
     * Check and close the records of this form, and hand them to the Rust part. A record with a
     * wrong or missing answer stays open. One at a time, whatever screen asks.
     */
    fun close(form: SiebenForm): Closed = synchronized(CLOSING) {
        listen()
        // another app that took the address must not get the records
        if (!Native.serving()) throw CannotDo(context.getString(TEXT.sieben_not_listening))
        val service = odk.instancesDataService()
        written { service.finalizeAllDrafts(project) { it.formId == form.id } }

        val (needCheck, closed) = notHandedOver(form.id).partition { it.isDraft() }
        val results = if (closed.isEmpty()) {
            emptyList()
        } else {
            service.sendInstances(project, closed, "", "${form.url}/submission", false, "", { false })
        }
        val failed = results.filterIsInstance<InstanceUploadResult.Error>()
        val left = notHandedOver(form.id).count { !it.isDraft() }
        val ready = forms().first { it.id == form.id }.noReceipt
        Closed(ready, needCheck.size, left, failed.firstOrNull()?.exception?.message.orEmpty())
    }

    /** The locked files with every record that the base has not confirmed. */
    fun files(form: SiebenForm): List<File> {
        val folder = File(context.getExternalFilesDir(null), "to-send")
        if (!folder.isDirectory && !folder.mkdirs()) {
            throw CannotDo(context.getString(TEXT.sieben_no_room))
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.ROOT).format(Date())
        val files = said(Native.make(form.id, folder.path, stamp)).getJSONArray("files")
        return (0 until files.length()).map { File(files.getString(it)) }
    }

    /** Whether the base of this form is receiving on this Wi-Fi now. */
    fun answers(form: SiebenForm): Boolean = wifi.place(form.id)?.let(wifi::answers) ?: false

    /**
     * Send every record the base has not confirmed, over the Wi-Fi. Each answer is a receipt; a
     * record without one stays here.
     */
    fun deliver(form: SiebenForm): Delivered {
        val place = wifi.place(form.id) ?: throw NotThere(context.getString(TEXT.sieben_not_there))
        val before = forms().first { it.id == form.id }.noReceipt
        val notes = files(form).flatMap { file ->
            val answer = wifi.send(place, file)
            answer.receipt?.let { said(Native.open(it)) }
            if (!file.delete()) Timber.w("A file that was sent is still there: ${file.name}")
            answer.notes
        }
        val left = forms().first { it.id == form.id }.noReceipt
        return Delivered(before - left, left, notes)
    }

    /** Records that went out from this phone and are still on it. */
    private fun sent(form: String): List<Instance> =
        odk.instancesRepositoryProvider().create(project).allNotDeleted
            .filter { it.formId == form && it.status == Instance.STATUS_SUBMITTED }

    /** The forms with records that can go to the base once more, and how many. */
    fun canGoAgain(): List<Pair<SiebenForm, Int>> =
        forms().filter { it.wrong.isEmpty() }.map { it to sent(it.id).size }.filter { it.second > 0 }

    /**
     * The base lost its records: hand all of them to the Rust part once more. Cut short, it can be
     * done again; the base takes no record twice.
     */
    fun again(form: SiebenForm) = synchronized(CLOSING) {
        listen()
        if (!Native.serving()) throw CannotDo(context.getString(TEXT.sieben_not_listening))
        val wrong = Native.again(form.id)
        if (wrong.isNotEmpty()) throw CannotDo(wrong)
        val results = written {
            odk.instancesDataService().sendInstances(
                project, sent(form.id), "", "${form.url}/submission", false, "", { false }
            )
        }
        val failed = results.filterIsInstance<InstanceUploadResult.Error>().firstOrNull()
        if (failed != null) throw CannotDo(failed.exception.message.orEmpty())
    }

    fun call(name: String) {
        val wrong = Native.call(name)
        if (wrong.isNotEmpty()) throw CannotDo(wrong)
    }

    private fun said(answer: String): JSONObject {
        val json = JSONObject(answer)
        if (json.has("wrong")) throw CannotDo(json.getString("wrong"))
        return json
    }

    companion object {
        private val CLOSING = Any()

        /** Messengers take no larger files. */
        private const val LARGEST = 64 * 1024 * 1024

        /**
         * ODK keeps forms in projects. We have one, made at the first start. No server: the
         * address is this phone. "Finalize" is hidden, since Send does it.
         */
        @Synchronized
        fun prepare(context: Context) {
            val odk = DaggerUtils.getComponent(context)
            if (odk.projectsRepository().getAll().isNotEmpty()) return
            val result = odk.projectCreator().createNewProject(PROJECT, true)
            check(result == ProjectConfigurationResult.SUCCESS) { "The project was not made: $result" }
        }

        private const val PROJECT = """{
            "general": {
                "server_url": "http://127.0.0.1",
                "form_update_mode": "manual",
                "autosend": "off"
            },
            "admin": {
                "finalize_in_form_entry": false,
                "bulk_finalize": false,
                "change_server": false,
                "autosend": false
            },
            "project": { "name": "EpiInfoSieben Collect", "icon": "E", "color": "#1F4F9A" }
        }"""
    }
}

internal typealias TEXT = org.odk.collect.android.R.string

/** ODK's own words, translated already. */
internal typealias STRINGS = org.odk.collect.strings.R.string

private fun java.io.InputStream.readBytesUpTo(largest: Int): ByteArray? {
    val all = java.io.ByteArrayOutputStream()
    val piece = ByteArray(65536)
    while (true) {
        val n = read(piece)
        if (n < 0) return all.toByteArray()
        all.write(piece, 0, n)
        if (all.size() > largest) return null
    }
}

/** The first answers in a record; none when it cannot be read. */
internal fun firstAnswers(record: File, most: Int): List<String> {
    val root = try {
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(record).documentElement
    } catch (e: IOException) {
        Timber.w(e)
        return emptyList()
    } catch (e: SAXException) {
        Timber.w(e)
        return emptyList()
    }
    return answers(root).filter { it.isNotBlank() }.map { it.trim().take(40) }.take(most).toList()
}

private fun answers(of: Node): Sequence<String> {
    val inside = (0 until of.childNodes.length).map { of.childNodes.item(it) }
        .filter { it.nodeType == Node.ELEMENT_NODE }
    // the form's own notes are not answers
    if (of.nodeName.substringAfter(':') == "meta") return emptySequence()
    if (inside.isEmpty()) return sequenceOf(of.textContent)
    return inside.asSequence().flatMap(::answers)
}
