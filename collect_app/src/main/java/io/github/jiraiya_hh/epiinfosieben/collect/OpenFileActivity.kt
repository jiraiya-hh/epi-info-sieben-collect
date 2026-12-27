package io.github.jiraiya_hh.epiinfosieben.collect

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.odk.collect.android.formmanagement.FormFillingIntentFactory
import org.odk.collect.android.external.FormsContract
import org.odk.collect.android.injection.DaggerUtils
import org.odk.collect.android.mainmenu.MainMenuActivity
import org.odk.collect.strings.localization.LocalizedActivity
import timber.log.Timber

/** A file from the base, tapped in a messenger or chosen on our own screen; or its code. */
class OpenFileActivity : LocalizedActivity() {
    private val work by lazy { DaggerUtils.getComponent(this).scheduler() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val from = from()
        if (from == null) {
            say(getString(TEXT.sieben_no_file))
            return
        }
        work.immediate(
            { runCatching { Base.prepare(this); open(from) } },
            { result -> if (!isFinishing && !isDestroyed) result.fold(::opened, ::failed) }
        )
    }

    private fun open(from: Uri): FromBase {
        val base = Base(this)
        val code = intent.getStringExtra(CODE) ?: from.toString().takeIf { from.scheme == "sieben" }
        return if (code == null) base.open(from) else base.scan(code)
    }

    private fun from(): Uri? = when (intent.action) {
        Intent.ACTION_SEND ->
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        else -> intent.data
    }

    private fun opened(what: FromBase) = when (what) {
        is FromBase.Receipt -> say(
            resources.getQuantityString(PLURAL.sieben_receipt, what.records, what.records, what.title)
        )
        is FromBase.Form -> offer(what.form)
    }

    /** The form is here: the first record is one tap away. */
    private fun offer(form: SiebenForm) {
        MaterialAlertDialogBuilder(this)
            .setTitle(form.title)
            .setMessage(TEXT.sieben_form_ready)
            .setPositiveButton(TEXT.sieben_new_record) { _, _ -> newRecord(form) }
            .setNegativeButton(TEXT.sieben_later) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun failed(why: Throwable) = say(words(why))

    /** Back to where the person was: a messenger, or our first screen. */
    private fun say(words: String) {
        MaterialAlertDialogBuilder(this)
            .setMessage(words)
            .setPositiveButton(STRINGS.ok) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    /**
     * A new record, with our first screen behind it. Nothing is closed: a record that is being
     * filled in stays open below.
     */
    private fun newRecord(form: SiebenForm) {
        work.immediate({ runCatching { Base(this).blankForm(form) } }, { result ->
            if (!isFinishing && !isDestroyed) {
                result.onSuccess(::fillIn).onFailure(::failed)
            }
        })
    }

    private fun fillIn(blank: Long) {
        val home = Intent(this, MainMenuActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivities(arrayOf(home, fillIn(this, blank)))
        finish()
    }

    companion object {
        private const val CODE = "code"

        /** For a code scanned on our own screen, whatever is in it. */
        fun scanned(context: Context, code: String): Intent =
            Intent(context, OpenFileActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.EMPTY)
                .putExtra(CODE, code)
    }
}

internal typealias PLURAL = org.odk.collect.android.R.plurals

internal fun fillIn(context: Context, form: Long): Intent {
    val project = DaggerUtils.getComponent(context).currentProjectProvider().requireCurrentProject()
    return FormFillingIntentFactory.newFormIntent(context, FormsContract.getUri(project.uuid, form))
}

/** What went wrong, for the person. What we did not foresee goes to the log as well. */
internal fun Context.words(why: Throwable): String {
    if (why is CannotDo) return why.message.orEmpty()
    Timber.e(why)
    return getString(TEXT.sieben_failed, why.message ?: why.javaClass.simpleName)
}
