package org.parkjw.apps.toktok

import android.app.Activity
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.addTextChangedListener
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.parkjw.apps.toktok.databinding.SheetEndpointBinding
import org.parkjw.apps.toktok.databinding.SheetOpenrouterBinding
import org.parkjw.apps.toktok.databinding.SheetWordsBinding
import org.parkjw.apps.toktok.databinding.WordChipBinding
import java.io.IOException

/** Bottom sheets that edit one group of settings each. */
class SettingsSheets(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val onSaved: () -> Unit
) {

    fun showStt() {
        val b = SheetEndpointBinding.inflate(activity.layoutInflater)
        b.sheetTitle.setText(R.string.section_stt)
        b.skip.isVisible = false
        b.url.setText(Prefs.getSttUrl(activity))
        b.key.setText(Prefs.getSttKey(activity))
        b.model.setText(Prefs.getSttModel(activity))
        b.provider.setText(Prefs.getSttProvider(activity))
        showEndpoint(b, Prefs.DEFAULT_STT_MODEL, { SpeechApi.checkTranscribe(it) }) { url ->
            Prefs.setSttUrl(activity, url)
            Prefs.setSttKey(activity, b.key.value())
            Prefs.setSttModel(activity, b.model.value())
            Prefs.setSttProvider(activity, b.provider.value())
        }
    }

    fun showCorrection() {
        val b = SheetEndpointBinding.inflate(activity.layoutInflater)
        b.sheetTitle.setText(R.string.section_corr)
        b.skip.isChecked = Prefs.isSkipCorrection(activity)
        b.url.setText(Prefs.getCorrUrl(activity))
        b.key.setText(Prefs.getCorrKey(activity))
        b.model.setText(Prefs.getCorrModel(activity))
        b.provider.setText(Prefs.getCorrProvider(activity))
        showEndpoint(b, Prefs.DEFAULT_CORR_MODEL, { SpeechApi.correct(it, "안녕하세요") }) { url ->
            Prefs.setSkipCorrection(activity, b.skip.isChecked)
            Prefs.setCorrUrl(activity, url)
            Prefs.setCorrKey(activity, b.key.value())
            Prefs.setCorrModel(activity, b.model.value())
            Prefs.setCorrProvider(activity, b.provider.value())
        }
    }

    /** Adding and removing words saves right away, so there is no save button. */
    fun showWords() {
        val b = SheetWordsBinding.inflate(activity.layoutInflater)
        fun render() {
            val words = Prefs.getWords(activity)
            b.chips.removeAllViews()
            words.forEach { word ->
                val chip = WordChipBinding.inflate(activity.layoutInflater, b.chips, true).root
                chip.text = word
                chip.closeIconContentDescription =
                    activity.getString(R.string.remove_word_fmt, word)
                chip.setOnCloseIconClickListener {
                    Prefs.setWords(activity, Prefs.getWords(activity) - word)
                    render()
                }
            }
            b.empty.isVisible = words.isEmpty()
            onSaved()
        }
        fun add() {
            val added = Prefs.splitWords(b.word.value())
            b.word.setText("")
            if (added.isEmpty()) return
            // Newest first: the speech server only gets the start of a long list.
            Prefs.setWords(activity, (added + Prefs.getWords(activity)).distinct())
            render()
        }
        b.add.setOnClickListener { add() }
        b.word.setOnEditorActionListener { _, _, _ ->
            add()
            true // keep the keyboard open for the next word
        }
        render()
        open(b.root)
    }

    fun showOpenRouter() {
        val b = SheetOpenrouterBinding.inflate(activity.layoutInflater)
        b.key.setText(Prefs.getApiKey(activity))
        b.fallback.isChecked = Prefs.isFallback(activity)
        b.sttModel.setText(Prefs.getFallbackSttModel(activity))
        b.sttModel.hint = Prefs.DEFAULT_STT_MODEL
        b.corrModel.setText(Prefs.getFallbackCorrModel(activity))
        b.corrModel.hint = Prefs.DEFAULT_CORR_MODEL
        b.fallbackModels.isVisible = b.fallback.isChecked
        b.fallback.setOnCheckedChangeListener { _, checked ->
            b.fallbackModels.isVisible = checked
        }
        val dialog = open(b.root)
        b.save.setOnClickListener {
            Prefs.setApiKey(activity, b.key.value())
            Prefs.setFallback(activity, b.fallback.isChecked)
            Prefs.setFallbackSttModel(activity, b.sttModel.value())
            Prefs.setFallbackCorrModel(activity, b.corrModel.value())
            finish(dialog)
        }
    }

    private fun showEndpoint(
        b: SheetEndpointBinding,
        defaultModel: String,
        check: suspend (Endpoint) -> Unit,
        save: (String) -> Unit
    ) {
        // A custom server needs its own key; OpenRouter needs a provider instead.
        fun showFields() {
            val url = cleanUrl(b.url)
            val openRouter = url.isEmpty() || Endpoint.isOpenRouterUrl(url)
            b.keyLabel.isVisible = !openRouter
            b.keyLayout.isVisible = !openRouter
            b.providerLabel.isVisible = openRouter
            b.providerLayout.isVisible = openRouter
        }
        showFields()
        b.url.addTextChangedListener {
            b.urlLayout.error = null
            showFields()
        }

        /** The cleaned URL, or null after marking the field as wrong. */
        fun validUrl(): String? {
            val url = cleanUrl(b.url)
            if (url.isEmpty() || Endpoint.isValidUrl(url)) return url
            b.urlLayout.error = activity.getString(R.string.url_error)
            return null
        }

        fun showResult(text: String, color: Int) {
            b.result.isVisible = true
            b.result.text = text
            b.result.setTextColor(ContextCompat.getColor(activity, color))
        }

        var job: Job? = null
        b.check.setOnClickListener {
            val url = validUrl() ?: return@setOnClickListener
            val target = Prefs.endpoint(
                activity, url, b.key.value(),
                b.model.value().ifBlank { defaultModel }, b.provider.value()
            )
            job?.cancel()
            showResult(activity.getString(R.string.checking), R.color.body)
            job = scope.launch {
                val started = SystemClock.elapsedRealtime()
                try {
                    check(target)
                    val seconds = (SystemClock.elapsedRealtime() - started) / 1000f
                    showResult(activity.getString(R.string.check_ok, seconds), R.color.link)
                } catch (e: IOException) {
                    val text = if (e is ApiException && e.isUnauthorized) {
                        activity.getString(R.string.check_unauthorized)
                    } else {
                        activity.getString(R.string.check_failed, e.message ?: "")
                    }
                    showResult(text, R.color.error)
                } catch (e: org.json.JSONException) {
                    showResult(
                        activity.getString(R.string.check_failed, e.message ?: ""), R.color.error
                    )
                }
            }
        }
        val dialog = open(b.root)
        dialog.setOnDismissListener { job?.cancel() }
        b.save.setOnClickListener {
            save(validUrl() ?: return@setOnClickListener)
            finish(dialog)
        }
    }

    private fun open(view: View) = BottomSheetDialog(activity).apply {
        setContentView(view)
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        show()
    }

    private fun finish(dialog: BottomSheetDialog) {
        dialog.dismiss()
        Toast.makeText(activity, R.string.saved, Toast.LENGTH_SHORT).show()
        onSaved()
    }

    private fun EditText.value() = text.toString().trim()

    /** Accepts a pasted full endpoint too. */
    private fun cleanUrl(field: EditText) = field.value().trimEnd('/')
        .removeSuffix("/chat/completions")
        .removeSuffix("/audio/transcriptions")
}
