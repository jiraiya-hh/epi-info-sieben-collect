package io.github.jiraiya_hh.epiinfosieben.collect

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager.LayoutParams
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.MenuProvider
import androidx.core.view.allViews
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.odk.collect.android.R
import org.odk.collect.android.activities.AboutActivity
import org.odk.collect.android.activities.DeleteFormsActivity
import org.odk.collect.android.activities.ScannerWithFlashlightActivity
import org.odk.collect.android.databinding.SiebenFormBinding
import org.odk.collect.android.databinding.SiebenHomeBinding
import org.odk.collect.android.formmanagement.FormFillingIntentFactory
import org.odk.collect.android.injection.DaggerUtils
import org.odk.collect.android.preferences.screens.ProjectPreferencesActivity
import org.odk.collect.permissions.PermissionListener
import timber.log.Timber
import java.io.File

/** The first screen: for each form one main button, and Send when there is something to send. */
class HomeFragment : Fragment(), MenuProvider {
    private val base by lazy { Base(requireContext().applicationContext) }
    private val work by lazy { DaggerUtils.getComponent(requireActivity()).scheduler() }
    private var screen: SiebenHomeBinding? = null

    /** The forms as last shown. */
    private var forms = emptyList<SiebenForm>()

    /** A button's work is going on: a second tap must not start it again. */
    private var working = false

    /** Another screen is about to open; until we are back, taps on this one do nothing. */
    private var leaving = false

    private val chooseFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) {
            leave(
                Intent(requireContext(), OpenFileActivity::class.java)
                    .setAction(Intent.ACTION_VIEW)
                    .setData(file)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        }
    }

    private val scanCode = registerForActivityResult(ScanContract()) { result ->
        // nothing: the person went back
        result.contents?.let { leave(OpenFileActivity.scanned(requireContext(), it)) }
    }

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, state: Bundle?): View {
        val made = SiebenHomeBinding.inflate(inflater, parent, false)
        screen = made
        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(made.root.findViewById(org.odk.collect.androidshared.R.id.toolbar))
        activity.title = getString(TEXT.collect_app_name)
        activity.addMenuProvider(this, viewLifecycleOwner)
        made.openFile.setOnClickListener { chooseFile() }
        made.openAnother.setOnClickListener { chooseFile() }
        made.scan.setOnClickListener { scanCode() }
        made.scanAnother.setOnClickListener { scanCode() }
        return made.root
    }

    override fun onDestroyView() {
        screen = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        leaving = false
        refresh()
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.sieben_home, menu)
    }

    override fun onMenuItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.sieben_name -> askName(TEXT.sieben_save) {}
            R.id.sieben_everything -> sendEverything()
            R.id.sieben_delete -> open(DeleteFormsActivity::class.java)
            R.id.sieben_settings -> open(ProjectPreferencesActivity::class.java)
            R.id.sieben_about -> open(AboutActivity::class.java)
            else -> return false
        }
        return true
    }

    private fun open(what: Class<*>) = leave(Intent(requireContext(), what))

    private fun leave(to: Intent) {
        if (working || leaving) return
        leaving = true
        startActivity(to)
    }

    private fun chooseFile() {
        if (working || leaving) return
        try {
            chooseFile.launch(arrayOf("*/*"))
        } catch (e: ActivityNotFoundException) {
            Timber.w(e)
            say(getString(TEXT.sieben_no_files_app))
        }
    }

    private fun scanCode() {
        if (working || leaving) return
        val permissions = DaggerUtils.getComponent(requireActivity()).permissionsProvider()
        val scan = ScanOptions()
            .setCaptureActivity(ScannerWithFlashlightActivity::class.java)
            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        permissions.requestCameraPermission(
            requireActivity(),
            object : PermissionListener {
                override fun granted() {
                    if (isAdded) scanCode.launch(scan)
                }
            }
        )
    }

    /** Do this beside the screen, then show the result, if the screen is still there. */
    private fun <T> beside(job: () -> T, done: () -> Unit = {}, show: (T) -> Unit) {
        work.immediate({ runCatching(job) }, { result ->
            done()
            if (screen != null && isAdded) {
                result.onSuccess(show).onFailure { say(requireContext().words(it)) }
            }
        })
    }

    /** The same for a button: until it is done, no other button works. */
    private fun <T> act(job: () -> T, show: (T) -> Unit) {
        if (working || leaving) return
        working = true
        enable(false)
        beside(job, { working = false; refresh() }, show)
    }

    private fun enable(on: Boolean) {
        val screen = screen ?: return
        val buttons = screen.root.allViews.filterIsInstance<MaterialButton>()
        buttons.forEach { it.isEnabled = on }
    }

    private fun refresh() = beside({ base.forms() }, show = ::show)

    private fun show(forms: List<SiebenForm>) {
        val screen = screen ?: return
        this.forms = forms
        screen.nothingYet.isVisible = forms.isEmpty()
        screen.another.isVisible = forms.isNotEmpty()
        screen.forms.removeAllViews()
        forms.forEach { form ->
            val card = SiebenFormBinding.inflate(layoutInflater, screen.forms, true)
            show(card, form)
        }
        enable(!working)
    }

    private fun show(card: SiebenFormBinding, form: SiebenForm) {
        val usable = form.wrong.isEmpty()
        card.title.text = form.title
        card.wrong.isVisible = !usable
        card.wrong.text = form.wrong
        card.newRecord.isVisible = usable
        card.newRecord.setOnClickListener { newRecord(form) }

        val toSend = form.drafts + form.closed
        card.open.isVisible = toSend > 0
        card.open.text = count(PLURAL.sieben_open, toSend)
        card.correct.isVisible = form.drafts > 0
        card.correct.setOnClickListener { correct(form) }
        card.noReceipt.isVisible = form.noReceipt > 0
        card.noReceipt.text = count(PLURAL.sieben_no_receipt, form.noReceipt)
        card.send.isVisible = toSend + form.noReceipt > 0
        card.send.setText(if (toSend > 0) TEXT.sieben_send else TEXT.sieben_send_again)
        card.send.setOnClickListener { send(card, form) }
        card.note.isVisible = card.send.isVisible
        card.note.setText(
            when {
                toSend > 0 -> TEXT.sieben_once
                form.wifi -> TEXT.sieben_wait_wifi
                else -> TEXT.sieben_wait
            }
        )
        card.arrived.isVisible = form.arrived > 0
        card.arrived.text = count(PLURAL.sieben_arrived, form.arrived)
    }

    private fun count(words: Int, n: Int) = resources.getQuantityString(words, n, n)

    private fun newRecord(form: SiebenForm) =
        act({ base.blankForm(form) }) { leave(fillIn(requireContext(), it)) }

    /** One record opens at once; of several, the person chooses. */
    private fun correct(form: SiebenForm) = act({ base.drafts(form) }) { drafts ->
        if (drafts.size == 1) {
            correct(drafts[0])
        } else {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(TEXT.sieben_see)
                .setItems(drafts.map { it.words }.toTypedArray()) { _, n -> correct(drafts[n]) }
                .show()
        }
    }

    private fun correct(draft: Draft) =
        leave(FormFillingIntentFactory.editDraftFormIntent(requireContext(), draft.uri))

    /**
     * Over the Wi-Fi when the base showed its code, else in a file. The base is looked for first:
     * while it does not answer, the records stay open and can be corrected.
     */
    private fun send(card: SiebenFormBinding, form: SiebenForm) {
        if (form.name.isEmpty()) {
            askName(TEXT.sieben_send) { send(card, form.copy(name = it)) }
            return
        }
        if (form.wifi) {
            overWifi(form)
        } else {
            close(form, ::share)
        }
        card.send.setText(TEXT.sieben_locking)
    }

    private fun overWifi(form: SiebenForm) = act({ base.answers(form) }) { there ->
        if (there) close(form, ::deliver) else askAnotherWay(form)
    }

    /** Close the records, then send them this way. */
    private fun close(form: SiebenForm, sendOff: (SiebenForm) -> Unit) =
        act({ base.close(form) }) { closed ->
            when {
                closed.needCheck > 0 -> sayNeedCheck(form, closed, sendOff)
                closed.notHandedOver > 0 -> say(notHandedOver(closed))
                else -> sendOff(form)
            }
        }

    private fun notHandedOver(closed: Closed) =
        "${count(PLURAL.sieben_left, closed.notHandedOver)}\n\n${closed.why}".trim()

    private fun sayNeedCheck(form: SiebenForm, closed: Closed, sendOff: (SiebenForm) -> Unit) {
        var words = count(PLURAL.sieben_need_answer, closed.needCheck)
        if (closed.notHandedOver > 0) words += "\n\n${notHandedOver(closed)}"
        val question = MaterialAlertDialogBuilder(requireContext())
            .setMessage(words)
            .setPositiveButton(TEXT.sieben_correct) { _, _ -> correct(form) }
        if (closed.ready > 0) {
            question.setNegativeButton(TEXT.sieben_send_others) { _, _ -> sendOff(form) }
        }
        question.show()
    }

    /**
     * The base sees whose records they are. Asked once, at the first sending; the menu can
     * change it. An empty name keeps the question open.
     */
    private fun askName(button: Int, then: (String) -> Unit) {
        val box = layoutInflater.inflate(R.layout.sieben_name, null)
        val name = box.findViewById<EditText>(R.id.name)
        name.setText(forms.firstOrNull { it.name.isNotEmpty() }?.name.orEmpty())
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(TEXT.sieben_who)
            .setMessage(TEXT.sieben_who_why)
            .setView(box)
            .setPositiveButton(button, null)
            .setNegativeButton(STRINGS.cancel, null)
            .create()
        dialog.window?.setSoftInputMode(LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        name.requestFocus()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = name.text.toString().trim()
            if (text.isEmpty()) return@setOnClickListener
            dialog.dismiss()
            act({ base.call(text) }) { then(text) }
        }
    }

    /** To the base that has just answered. */
    private fun deliver(form: SiebenForm) = act({ base.deliver(form) }) { say(delivered(it)) }

    private fun delivered(what: Delivered): String {
        val arrived = if (what.arrived > 0) count(PLURAL.sieben_has_it, what.arrived) else ""
        val left = if (what.left > 0) count(PLURAL.sieben_not_taken, what.left) else ""
        val words = listOf(arrived, left).filter { it.isNotEmpty() } + what.notes
        return words.joinToString("\n\n").ifEmpty { getString(TEXT.sieben_nothing_to_send) }
    }

    /** The base lost its records and asks for them. Of several forms, the person chooses. */
    private fun sendEverything() = act({ base.canGoAgain() }) { found ->
        when (found.size) {
            0 -> say(getString(TEXT.sieben_nothing_to_send))
            1 -> askEverything(found[0].first, found[0].second)
            else -> MaterialAlertDialogBuilder(requireContext())
                .setTitle(TEXT.sieben_everything)
                .setItems(found.map { it.first.title }.toTypedArray()) { _, n ->
                    askEverything(found[n].first, found[n].second)
                }
                .show()
        }
    }

    private fun askEverything(form: SiebenForm, records: Int) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(TEXT.sieben_everything)
            .setMessage(count(PLURAL.sieben_everything_why, records))
            .setPositiveButton(TEXT.sieben_send) { _, _ ->
                act({ base.again(form) }) { if (form.wifi) overWifi(form) else share(form) }
            }
            .setNegativeButton(STRINGS.cancel, null)
            .show()
    }

    private fun askAnotherWay(form: SiebenForm) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(TEXT.sieben_not_there)
            .setPositiveButton(TEXT.sieben_try_again) { _, _ -> overWifi(form) }
            .setNegativeButton(TEXT.sieben_as_file) { _, _ -> close(form, ::share) }
            .setNeutralButton(TEXT.sieben_scan) { _, _ -> scanCode() }
            .show()
    }

    private fun share(form: SiebenForm) = act({ base.files(form) }) { files ->
        if (files.isEmpty()) say(getString(TEXT.sieben_nothing_to_send)) else choose(files)
    }

    /** The person chooses the messenger. The file is locked: only the base can open it. */
    private fun choose(files: List<File>) {
        val context = requireContext()
        val addresses = files.map { FileProvider.getUriForFile(context, "${context.packageName}.provider", it) }
        val one = addresses.size == 1
        val send = Intent(if (one) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE)
            .setType("application/octet-stream")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (one) {
            send.putExtra(Intent.EXTRA_STREAM, addresses[0])
        } else {
            send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(addresses))
        }
        send.clipData = ClipData.newRawUri("", addresses[0]).apply {
            addresses.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        // this app and EpiInfoSieben Link open such files too, but only the base's
        val own = arrayOf(
            ComponentName(context, OpenFileActivity::class.java),
            ComponentName(LINK, "$LINK.MainActivity")
        )
        leave(
            Intent.createChooser(send, getString(TEXT.sieben_send_how))
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, own)
        )
    }

    private fun say(words: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(words)
            // a stray tap beside it must not take the words away
            .setCancelable(false)
            .setPositiveButton(STRINGS.ok, null)
            .show()
    }

    private companion object {
        const val LINK = "io.github.jiraiya_hh.epiinfosieben.link"
    }
}
