package com.friday.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var button: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(64, 64, 64, 64)
            setBackgroundColor(Color.parseColor("#0B1020"))
        }
        val title = TextView(this).apply {
            text = "FRIDAY"
            textSize = 40f
            setTextColor(Color.parseColor("#4FC3F7"))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 48, 0, 48)
        }
        button = Button(this).apply {
            textSize = 18f
            setOnClickListener { toggle() }
        }
        val help = TextView(this).apply {
            text = "Say: \"Wake up Friday\"\n" +
                "Then: \"torch on\" / \"टॉर्च ऑन करो\" / \"ফ্ল্যাশ লাইট অফ করো\"\n" +
                "Or: \"open YouTube\" / \"यूट्यूब खोलो\" / \"ক্যামেরা খোলো\""
            textSize = 14f
            setTextColor(Color.parseColor("#90A4AE"))
            gravity = Gravity.CENTER
            setPadding(0, 48, 0, 0)
        }
        root.addView(title)
        root.addView(status)
        root.addView(button)
        root.addView(help)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun refreshUi() {
        if (FridayService.running) {
            status.text = "Friday is ON and listening"
            button.text = "Turn Friday OFF"
        } else {
            status.text = "Friday is OFF"
            button.text = "Turn Friday ON"
        }
    }

    private fun toggle() {
        if (FridayService.running) {
            startService(Intent(this, FridayService::class.java).setAction(FridayService.ACTION_STOP))
            status.postDelayed({ refreshUi() }, 400)
        } else {
            ensurePermissionsThenStart()
        }
    }

    private fun ensurePermissionsThenStart() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) needed += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) needed += Manifest.permission.POST_NOTIFICATIONS

        if (needed.isEmpty()) afterBasicPermissions() else requestPermissions(needed.toTypedArray(), 100)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (micOk) afterBasicPermissions() else status.text = "Microphone permission is needed, otherwise Friday cannot listen"
    }

    // ऐप खोलने के लिए "Display over other apps" की इजाज़त चाहिए
    private fun afterBasicPermissions() {
        if (!Settings.canDrawOverlays(this)) {
            status.text = "Allow \"Display over other apps\" for Friday to open apps,\nthen come back and tap \"Turn Friday ON\""
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        startFriday()
    }

    private fun startFriday() {
        ContextCompat.startForegroundService(this, Intent(this, FridayService::class.java))
        status.postDelayed({ refreshUi() }, 600)
    }
}
