package com.rifqydev.camera

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class CrashActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val report = intent.getStringExtra(RifqyApp.EXTRA_CRASH_REPORT)
            ?: getSharedPreferences(RifqyApp.CRASH_PREFS, Context.MODE_PRIVATE)
                .getString(RifqyApp.KEY_LAST_CRASH, null)
            ?: "Tidak ada rincian error yang terekam."

        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val topPad = (44 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            setPadding(pad, topPad, pad, pad)
        }

        val tvTitle = TextView(this).apply {
            text = "RIFQYCAMERA CRASH REPORT"
            setTextColor(Color.parseColor("#FF5252"))
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, (12 * density).toInt())
        }
        root.addView(tvTitle)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, (12 * density).toInt())
        }

        val btnCopy = Button(this).apply {
            text = "SALIN ERROR"
            setOnClickListener {
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("RifqyCameraCrash", report))
                    Toast.makeText(this@CrashActivity, "Error berhasil disalin!", Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {}
            }
        }

        val btnRestart = Button(this).apply {
            text = "BUKA ULANG"
            setOnClickListener {
                try {
                    getSharedPreferences(RifqyApp.CRASH_PREFS, Context.MODE_PRIVATE)
                        .edit()
                        .remove(RifqyApp.KEY_LAST_CRASH)
                        .commit()
                } catch (_: Throwable) {}

                val launchIntent = Intent(this@CrashActivity, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                startActivity(launchIntent)
                finish()
            }
        }

        btnRow.addView(btnCopy)
        btnRow.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams((10 * density).toInt(), 1)
        })
        btnRow.addView(btnRestart)
        root.addView(btnRow)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val tvReport = TextView(this).apply {
            text = report
            setTextColor(Color.parseColor("#EEEEEE"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        scroll.addView(tvReport)
        root.addView(scroll)

        setContentView(root)
    }
}
