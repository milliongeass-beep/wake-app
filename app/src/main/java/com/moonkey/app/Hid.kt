package com.moonkey.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper

/**
 * Makes the phone act as a Bluetooth keyboard + mouse (HID device role, Android 9+).
 * Lives as a singleton so the connection survives the screen being recreated.
 */
@SuppressLint("MissingPermission")
object Hid {
    const val NOT_SUPPORTED =
        "Your phone doesn't allow Bluetooth keyboard mode (the maker turned it off). Sorry, this app can't work on this phone."

    fun interface Listener {
        fun onStatus(text: String, connected: Boolean)
    }

    var listener: Listener? = null
    var status = "Starting…"
        private set
    var connected = false
        private set

    private var appCtx: Context? = null
    private var hid: BluetoothHidDevice? = null
    private var host: BluetoothDevice? = null
    private var proxyRequested = false
    private var registered = false

    private val main = Handler(Looper.getMainLooper())
    private val sendThread = HandlerThread("hid-send").apply { start() }
    private val sender = Handler(sendThread.looper)

    private const val PREFS = "moonkey"
    private const val KEY_LAST = "last_device"

    // Report 1 = keyboard (8 bytes), report 2 = mouse (4 bytes).
    private val REPORT_MAP = intArrayOf(
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01,
        0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65,
        0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
        0xC0,
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x02,
        0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01,
        0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x05, 0x81, 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38,
        0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
        0xC0, 0xC0
    ).map { it.toByte() }.toByteArray()

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@Hid.registered = registered
            if (registered) {
                setStatus(idleText(), false)
                val target = pluggedDevice ?: lastDevice()
                if (target != null) {
                    setStatus("Reconnecting to ${nameOf(target)}…", false)
                    hid?.connect(target)
                }
            } else {
                host = null
                setStatus(
                    "Keyboard mode got switched off. If you have another Bluetooth keyboard app, force stop it, then close and reopen this app.",
                    false
                )
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device
                    saveLast(device)
                    setStatus("Connected to ${nameOf(device)}. Type away!", true)
                }
                BluetoothProfile.STATE_CONNECTING ->
                    setStatus("Connecting to ${nameOf(device)}…", false)
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host == null || host?.address == device.address) {
                        host = null
                        setStatus(idleText(), false)
                    }
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            hid?.replyReport(device, type, id, ByteArray(if (id.toInt() == 2) 4 else 8))
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray?) {
            hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
        }
    }

    fun idleText() =
        "Not connected.\n1) Tap PAIR WITH TV below.\n2) On the TV: Settings → Connection → External Device Manager → Input Device Manager → Add Bluetooth device, pick this phone.\nAlready paired? Tap the TV's name below."

    fun adapter(ctx: Context): BluetoothAdapter? =
        ctx.getSystemService(BluetoothManager::class.java)?.adapter

    fun start(ctx: Context) {
        appCtx = ctx.applicationContext
        val h = hid
        if (h != null) {
            if (!registered) register(h) else publish()
            return
        }
        if (proxyRequested) {
            publish()
            return
        }
        val adapter = adapter(ctx) ?: run {
            setStatus("This phone has no Bluetooth.", false)
            return
        }
        proxyRequested = true
        val ok = adapter.getProfileProxy(appCtx, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    val dev = proxy as BluetoothHidDevice
                    hid = dev
                    register(dev)
                }
            }

            override fun onServiceDisconnected(profile: Int) {
                hid = null
                host = null
                registered = false
                proxyRequested = false
                setStatus("Bluetooth turned off. Turn it back on and reopen the app.", false)
            }
        }, BluetoothProfile.HID_DEVICE)
        if (!ok) {
            proxyRequested = false
            setStatus(NOT_SUPPORTED, false)
            return
        }
        setStatus("Starting keyboard mode…", false)
        main.postDelayed({ if (hid == null) setStatus(NOT_SUPPORTED, false) }, 5000)
    }

    private fun register(dev: BluetoothHidDevice) {
        val ctx = appCtx ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Moonlight Keyboard",
            "Phone keyboard and touchpad",
            "MoonKey",
            BluetoothHidDevice.SUBCLASS1_COMBO,
            REPORT_MAP
        )
        val ok = dev.registerApp(sdp, null, null, ctx.mainExecutor, callback)
        if (!ok) {
            setStatus(
                "Couldn't switch on keyboard mode. Force stop any other Bluetooth keyboard app, then close and reopen this one.",
                false
            )
        }
    }

    fun connectTo(device: BluetoothDevice) {
        val h = hid ?: return
        setStatus("Connecting to ${nameOf(device)}…", false)
        if (!h.connect(device)) setStatus("Couldn't connect to ${nameOf(device)}. Try pairing again from the TV.", false)
    }

    fun nameOf(d: BluetoothDevice): String = try {
        d.name ?: d.address
    } catch (e: SecurityException) {
        "device"
    }

    // ---------- sending ----------

    private fun report(id: Int, data: ByteArray) {
        val h = hid ?: return
        val d = host ?: return
        try {
            h.sendReport(d, id, data)
        } catch (_: Exception) {
        }
    }

    private fun pause(ms: Long) = try {
        Thread.sleep(ms)
    } catch (_: InterruptedException) {
    }

    fun tap(stroke: Stroke) = tap(listOf(stroke))

    fun tap(strokes: List<Stroke>) {
        sender.post {
            for (st in strokes) {
                if (st.key == 0) {
                    report(1, byteArrayOf(st.mods.toByte(), 0, 0, 0, 0, 0, 0, 0))
                } else {
                    if (st.mods != 0) {
                        report(1, byteArrayOf(st.mods.toByte(), 0, 0, 0, 0, 0, 0, 0))
                        pause(8)
                    }
                    report(1, byteArrayOf(st.mods.toByte(), 0, st.key.toByte(), 0, 0, 0, 0, 0))
                }
                pause(12)
                report(1, ByteArray(8))
                pause(12)
            }
        }
    }

    fun move(dx: Int, dy: Int) {
        sender.post {
            var x = dx
            var y = dy
            while (x != 0 || y != 0) {
                val sx = x.coerceIn(-127, 127)
                val sy = y.coerceIn(-127, 127)
                report(2, byteArrayOf(0, sx.toByte(), sy.toByte(), 0))
                x -= sx
                y -= sy
            }
        }
    }

    fun scroll(steps: Int) {
        sender.post { report(2, byteArrayOf(0, 0, 0, steps.coerceIn(-127, 127).toByte())) }
    }

    /** button: 1 = left, 2 = right */
    fun click(button: Int) {
        val bits = if (button == 2) 0x02 else 0x01
        sender.post {
            report(2, byteArrayOf(bits.toByte(), 0, 0, 0))
            pause(25)
            report(2, byteArrayOf(0, 0, 0, 0))
        }
    }

    // ---------- helpers ----------

    private fun lastDevice(): BluetoothDevice? {
        val ctx = appCtx ?: return null
        val addr = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST, null) ?: return null
        return try {
            adapter(ctx)?.getRemoteDevice(addr)
        } catch (_: Exception) {
            null
        }
    }

    private fun saveLast(d: BluetoothDevice) {
        appCtx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putString(KEY_LAST, d.address)?.apply()
    }

    private fun setStatus(text: String, isConnected: Boolean) {
        main.post {
            status = text
            connected = isConnected
            listener?.onStatus(text, isConnected)
        }
    }

    private fun publish() = setStatus(status, connected)
}
