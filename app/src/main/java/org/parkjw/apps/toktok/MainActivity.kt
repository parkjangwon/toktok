package org.parkjw.apps.toktok

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.addTextChangedListener
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.parkjw.apps.toktok.databinding.ActivityMainBinding
import org.parkjw.apps.toktok.databinding.RowItemBinding

/** Home screen: status, missing permissions, a place to try it, and settings rows. */
class MainActivity : AppCompatActivity() {

    companion object {
        const val GITHUB_URL = "https://github.com/parkjangwon/toktok"
    }

    private lateinit var binding: ActivityMainBinding
    private val scope = MainScope()
    private var lastBackPress = 0L

    private val pickImage = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val intent = Intent(this, CropActivity::class.java)
                .putExtra(CropActivity.EXTRA_URI, uri)
            cropImage.launch(intent)
        }
    }

    private val cropImage = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val path = result.data?.getStringExtra(CropActivity.RESULT_PATH)
            if (path != null) {
                Prefs.setButtonImagePath(this, path)
                refreshButtonPreview()
                notifyOverlayImageChanged()
                Toast.makeText(this, R.string.btn_image_saved, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Double back-press to exit
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val now = SystemClock.uptimeMillis()
                if (now - lastBackPress < 2000) {
                    finish()
                } else {
                    lastBackPress = now
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.back_twice),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        })

        SettingsSheets(this, scope, ::refresh).let { sheets ->
            binding.rowStt.root.setOnClickListener { sheets.showStt() }
            binding.rowCorr.root.setOnClickListener { sheets.showCorrection() }
            binding.rowWords.root.setOnClickListener { sheets.showWords() }
            binding.rowOpenRouter.root.setOnClickListener { sheets.showOpenRouter() }
        }
        binding.testInput.addTextChangedListener { showTiming() }

        binding.toggleOverlay.setOnClickListener {
            if (ToktokOverlayService.running) {
                stopService(Intent(this, ToktokOverlayService::class.java))
            } else if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, R.string.need_overlay, Toast.LENGTH_SHORT).show()
                openOverlaySettings()
            } else {
                startForegroundService(Intent(this, ToktokOverlayService::class.java))
            }
            scope.launch {
                delay(300)
                refresh()
            }
        }

        binding.permOverlay.root.setOnClickListener { openOverlaySettings() }
        binding.permMic.root.setOnClickListener {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.RECORD_AUDIO), 100
            )
        }
        binding.permA11y.root.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.permNotif.root.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ActivityCompat.requestPermissions(
                    this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101
                )
            }
        }

        binding.appVersion.text = getString(R.string.version_format, BuildConfig.VERSION_NAME)
        binding.btnGithub.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL)))
        }

        binding.changeImage.setOnClickListener { pickImage.launch("image/*") }
        binding.resetImage.setOnClickListener {
            Prefs.setButtonImagePath(this, null)
            refreshButtonPreview()
            notifyOverlayImageChanged()
            Toast.makeText(this, R.string.btn_image_reset_done, Toast.LENGTH_SHORT).show()
        }
        // Circular preview
        binding.btnPreview.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                outline.setOval(0, 0, view.width, view.height)
            }
        }
        binding.btnPreview.clipToOutline = true
        refreshButtonPreview()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
        // Android stops showing the dialog after repeated denials; open app settings instead.
        val permission = permissions.firstOrNull() ?: return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_DENIED &&
            !ActivityCompat.shouldShowRequestPermissionRationale(this, permission)
        ) {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }

    private fun refresh() {
        val on = ToktokOverlayService.running
        binding.statusTitle.setText(if (on) R.string.status_on else R.string.status_off)
        binding.statusDetail.setText(
            if (on) R.string.status_on_detail else R.string.status_off_detail
        )
        binding.statusDot.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, if (on) R.color.link else R.color.mute)
        )
        binding.toggleOverlay.setText(if (on) R.string.overlay_stop else R.string.overlay_start)

        showPermission(
            binding.permOverlay, R.string.perm_overlay, R.string.perm_overlay_why,
            Settings.canDrawOverlays(this)
        )
        showPermission(binding.permMic, R.string.perm_mic, R.string.perm_mic_why, hasMic())
        showPermission(
            binding.permA11y, R.string.perm_a11y, R.string.perm_a11y_why,
            ToktokAccessibilityService.isEnabled(this)
        )
        showPermission(binding.permNotif, R.string.perm_notif, R.string.perm_notif_why, hasNotif())
        binding.permSection.isVisible = listOf(
            binding.permOverlay, binding.permMic, binding.permA11y, binding.permNotif
        ).any { it.root.isVisible }

        showSettings()
        showTiming()
    }

    /** Only missing permissions are listed. */
    private fun showPermission(row: RowItemBinding, title: Int, why: Int, granted: Boolean) {
        row.root.isVisible = !granted
        row.rowTitle.setText(title)
        row.rowDetail.setText(why)
    }

    private fun showSettings() {
        fun describe(e: Endpoint) = getString(
            R.string.row_endpoint_fmt, e.model,
            if (e.isOpenRouter) "OpenRouter" else Uri.parse(e.baseUrl).host ?: e.baseUrl
        )
        binding.rowStt.rowTitle.setText(R.string.section_stt)
        binding.rowStt.rowDetail.text = describe(Prefs.sttEndpoint(this))
        binding.rowCorr.rowTitle.setText(R.string.section_corr)
        binding.rowCorr.rowDetail.text =
            if (Prefs.isSkipCorrection(this)) getString(R.string.row_corr_off)
            else describe(Prefs.corrEndpoint(this))
        val words = Prefs.getWords(this).size
        binding.rowWords.rowTitle.setText(R.string.section_words)
        binding.rowWords.rowDetail.text =
            if (words == 0) getString(R.string.row_words_none)
            else getString(R.string.row_words_fmt, words)
        val key = getString(
            if (Prefs.getApiKey(this).isBlank()) R.string.row_key_none else R.string.row_key_set
        )
        binding.rowOpenRouter.rowTitle.text = "OpenRouter"
        binding.rowOpenRouter.rowDetail.text =
            if (Prefs.isFallback(this)) getString(R.string.row_fallback_on, key) else key
    }

    private fun showTiming() {
        val t = Prefs.getLastTiming(this)
        fun seconds(v: Float) = getString(R.string.time_fmt, v)
        val failed = t?.correction == Timing.Correction.FAILED
        binding.timeStt.text = t?.let { seconds(it.stt) } ?: "–"
        binding.timeCorr.text = when (t?.correction) {
            null -> "–"
            Timing.Correction.DONE -> seconds(t.corr)
            Timing.Correction.SKIPPED -> getString(R.string.time_skipped)
            Timing.Correction.FAILED -> getString(R.string.time_failed)
        }
        binding.timeCorr.setTextColor(
            ContextCompat.getColor(this, if (failed) R.color.error else R.color.ink)
        )
        binding.timeTotal.text = t?.let { seconds(it.stt + it.corr) } ?: "–"
        binding.timeNote.text = when {
            t == null -> getString(R.string.time_note_none)
            failed -> getString(R.string.time_note_failed)
            else -> getString(R.string.time_note_fmt, t.speech)
        }
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(
        this, Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    private fun hasNotif() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

    private fun openOverlaySettings() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun refreshButtonPreview() {
        val custom = Prefs.getButtonImagePath(this)
        binding.resetImage.isVisible = custom != null
        if (custom != null) {
            try {
                val bmp = BitmapFactory.decodeFile(custom)
                if (bmp != null) {
                    binding.btnPreview.setImageBitmap(bmp)
                    return
                }
            } catch (_: Exception) {
            }
        }
        binding.btnPreview.setImageResource(R.drawable.avatar)
    }

    private fun notifyOverlayImageChanged() {
        if (ToktokOverlayService.running) {
            startService(
                Intent(this, ToktokOverlayService::class.java)
                    .setAction(ToktokOverlayService.ACTION_IMAGE_CHANGED)
            )
        }
    }
}
