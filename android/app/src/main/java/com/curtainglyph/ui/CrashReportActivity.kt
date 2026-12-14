package com.curtainglyph.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.curtainglyph.CurtainGlyphApp
import com.curtainglyph.databinding.ActivityCrashReportBinding

/**
 * Activity to display the last crash report with a copy button.
 * Shown automatically on app launch if a crash was recorded.
 */
class CrashReportActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCrashReportBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCrashReportBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val crashLog = CurtainGlyphApp.getCrashLog(this)
        
        if (crashLog == null) {
            finish()
            return
        }

        binding.textCrashLog.text = crashLog

        binding.buttonCopy.setOnClickListener {
            copyToClipboard(crashLog)
        }

        binding.buttonDismiss.setOnClickListener {
            CurtainGlyphApp.clearCrashLog(this)
            goToMain()
        }

        binding.buttonKeep.setOnClickListener {
            // Keep the log but proceed to main
            goToMain()
        }
    }

    override fun onBackPressed() {
        // Don't allow back - must dismiss or keep
        goToMain()
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Crash Report", text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(this, "Crash report copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    private fun goToMain() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        })
        finish()
    }
}
