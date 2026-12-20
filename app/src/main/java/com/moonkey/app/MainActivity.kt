package com.moonkey.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

@SuppressLint("MissingPermission", "SetTextI18n")
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var setupArea: View
    private lateinit var devices: LinearLayout
    private lateinit var input: EditText
    private lateinit var layoutToggle: Button

    private var german = true
    private var suppress = false

    private val prefs by lazy { getSharedPreferences("moonkey", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        status = findViewById(R.id.status)
        setupArea = findViewById(R.id.setupArea)
        devices = findViewById(R.id.devices)
        input = findViewById(R.id.input)
        layoutToggle = findViewById(R.id.layoutToggle)

        german = prefs.getBoolean("german", Locale.getDefault().language == "de")
        updateLayoutButton()
        layoutToggle.setOnClickListener {
            german = !german
            prefs.edit().putBoolean("german", german).apply()
            updateLayoutButton()
        }

        findViewById<Button>(R.id.pair).setOnClickListener { makeDiscoverable() }
        findViewById<Button>(R.id.btSettings).setOnClickListener { openBtSettings() }

        setupKeys()
        setupInput()

        Hid.listener = Hid.Listener { text, connected -> showStatus(text, connected) }
        showStatus(Hid.status, Hid.connected)
        startEverything()
    }

    override fun onResume() {
        super.onResume()
        refreshDevices()
    }

    override fun onDestroy() {
        if (Hid.listener != null) Hid.listener = null
        super.onDestroy()
    }

    // ---------- startup: permissions → bluetooth on → keyboard mode ----------

    private fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        else emptyArray()

    private fun hasPermissions() =
        neededPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun startEverything() {
        if (!hasPermissions()) {
            showStatus("Tap ALLOW on the popup so the app can use Bluetooth.", false)
            requestPermissions(neededPermissions(), REQ_PERMS)
            return
        }
        val adapter = Hid.adapter(this)
        if (adapter == null) {
            showStatus("This phone has no Bluetooth.", false)
            return
        }
        if (!adapter.isEnabled) {
            showStatus("Turning on Bluetooth…", false)
            try {
                startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE)
            } catch (e: Exception) {
                showStatus("Please turn on Bluetooth, then reopen this app.", false)
            }
            return
        }
        Hid.start(this)
        refreshDevices()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERMS) return
        if (hasPermissions()) {
            startEverything()
        } else {
            showStatus(
                "Bluetooth permission was denied. Long-press the app icon → App info → Permissions → Nearby devices → Allow, then reopen the app.",
                false
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_ENABLE -> startEverything()
            REQ_DISCOVER -> if (resultCode == RESULT_CANCELED) {
                Toast.makeText(this, "Opening Bluetooth settings instead. Leave that screen open while the TV searches.", Toast.LENGTH_LONG).show()
                openBtSettings()
            }
        }
    }

    private fun makeDiscoverable() {
        if (!hasPermissions()) {
            startEverything()
            return
        }
        Hid.start(this)
        try {
            val i = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
            startActivityForResult(i, REQ_DISCOVER)
            Toast.makeText(this, "Phone is visible for 5 min. Now search for Bluetooth devices on the TV.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            openBtSettings()
        }
    }

    private fun openBtSettings() {
        try {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (e: Exception) {
            Toast.makeText(this, "Open Settings → Bluetooth yourself.", Toast.LENGTH_LONG).show()
        }
    }

    // ---------- UI ----------

    private fun showStatus(text: String, connected: Boolean) {
        status.text = text
        status.setBackgroundColor(Color.parseColor(if (connected) "#1F5E3A" else "#5A2E2E"))
        setupArea.visibility = if (connected) View.GONE else View.VISIBLE
        if (!connected) refreshDevices()
    }

    private fun refreshDevices() {
        devices.removeAllViews()
        if (!hasPermissions()) return
        val bonded = try {
            Hid.adapter(this)?.bondedDevices ?: emptySet()
        } catch (e: SecurityException) {
            emptySet()
        }
        // TVs and computers first; skip headphones, watches etc.
        val list = bonded.filter {
            val major = it.bluetoothClass?.majorDeviceClass
            major != BluetoothClass.Device.Major.AUDIO_VIDEO || isTvLike(it.bluetoothClass)
        }.filter {
            val major = it.bluetoothClass?.majorDeviceClass
            major != BluetoothClass.Device.Major.WEARABLE && major != BluetoothClass.Device.Major.HEALTH
        }.sortedByDescending { isTvLike(it.bluetoothClass) }
        if (list.isEmpty()) return
        val label = TextView(this).apply {
            text = "Already paired? Tap to connect:"
            setTextColor(Color.parseColor("#B8B4E0"))
            setPadding(0, dp(8), 0, dp(2))
        }
        devices.addView(label)
        for (d in list.take(6)) {
            val b = Button(this).apply {
                text = Hid.nameOf(d)
                isAllCaps = false
                setOnClickListener { Hid.connectTo(d) }
            }
            devices.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        }
    }

    private fun isTvLike(c: BluetoothClass?): Boolean {
        if (c == null) return false
        return c.deviceClass == BluetoothClass.Device.AUDIO_VIDEO_VIDEO_DISPLAY_AND_LOUDSPEAKER ||
            c.deviceClass == BluetoothClass.Device.AUDIO_VIDEO_VIDEO_MONITOR ||
            c.deviceClass == BluetoothClass.Device.AUDIO_VIDEO_SET_TOP_BOX ||
            c.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER
    }

    private fun updateLayoutButton() {
        layoutToggle.text = if (german) "PC keyboard layout: German (QWERTZ) · tap to change"
        else "PC keyboard layout: US (QWERTY) · tap to change"
    }

    private fun setupKeys() {
        val row1 = findViewById<LinearLayout>(R.id.keysRow1)
        val row2 = findViewById<LinearLayout>(R.id.keysRow2)
        val k = KeyMap
        addKeys(
            row1, listOf(
                "Esc" to Stroke(0, k.ESC),
                "Tab" to Stroke(0, k.TAB),
                "Win" to Stroke(k.WIN, 0),
                "Alt+Tab" to Stroke(k.ALT, k.TAB),
                "⌫" to Stroke(0, k.BACKSPACE),
                "Del" to Stroke(0, k.DELETE)
            )
        )
        addKeys(
            row2, listOf(
                "←" to Stroke(0, k.LEFT),
                "↑" to Stroke(0, k.UP),
                "↓" to Stroke(0, k.DOWN),
                "→" to Stroke(0, k.RIGHT),
                "Space" to Stroke(0, k.SPACE),
                "Enter" to Stroke(0, k.ENTER)
            )
        )
    }

    private fun addKeys(row: LinearLayout, keys: List<Pair<String, Stroke>>) {
        for ((label, stroke) in keys) {
            val b = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 14f
                setPadding(0, 0, 0, 0)
                setOnClickListener { Hid.tap(stroke) }
            }
            row.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
    }

    private fun setupInput() {
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (suppress) return
                repeat(before) { Hid.tap(Stroke(0, KeyMap.BACKSPACE)) }
                for (i in start until start + count) typeChar(s[i])
            }

            override fun afterTextChanged(s: Editable) {
                if (!suppress && s.length > 300) clearInput()
            }
        })
        input.setOnEditorActionListener { _, actionId, event ->
            val isEnter = actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (isEnter) {
                Hid.tap(Stroke(0, KeyMap.ENTER))
                clearInput()
                true
            } else false
        }
        input.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when {
                keyCode == KeyEvent.KEYCODE_DEL && input.text.isEmpty() -> {
                    Hid.tap(Stroke(0, KeyMap.BACKSPACE)); true
                }
                keyCode == KeyEvent.KEYCODE_ENTER -> {
                    Hid.tap(Stroke(0, KeyMap.ENTER)); clearInput(); true
                }
                else -> false
            }
        }
    }

    private fun typeChar(c: Char) {
        val strokes = KeyMap.strokes(c, german) ?: return
        Hid.tap(strokes)
    }

    private fun clearInput() {
        suppress = true
        input.text.clear()
        suppress = false
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQ_PERMS = 1
        private const val REQ_ENABLE = 2
        private const val REQ_DISCOVER = 3
    }
}
