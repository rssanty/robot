package com.example.robotcontrol

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.robotcontrol.databinding.ActivityMainBinding
import kotlin.math.abs

class MainActivity : AppCompatActivity(), InputManager.InputDeviceListener {

    private lateinit var b: ActivityMainBinding
    private lateinit var inputManager: InputManager
    private val robot by lazy {
        BluetoothRobot(getSystemService(BluetoothManager::class.java)?.adapter)
    }

    private var gamepadMode = false
    private var current = Command.STOP
    private var speed = 150

    private var scrFwd = false
    private var scrBack = false
    private var scrLeft = false
    private var scrRight = false
    private var keyFB = 0
    private var keyLR = 0
    private var stickFB = 0
    private var stickLR = 0

    private var invertLR = false
    private var invertFB = false
    private val prefs by lazy { getSharedPreferences("robot", MODE_PRIVATE) }

    private val handler = Handler(Looper.getMainLooper())
    private var lastSent = Command.STOP
    private val keepAlive = object : Runnable {
        override fun run() {
            if (lastSent != Command.STOP) {
                robot.send(lastSent.code.toString())
                handler.postDelayed(this, KEEP_ALIVE_MS)
            }
        }
    }

    private var targetAddress: String? = null
    private var connecting = false
    private val reconnect = Runnable { tryConnectSaved() }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) showDevicePicker() else toast(R.string.perm_denied)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        inputManager = getSystemService(InputManager::class.java)

        targetAddress = prefs.getString("robotAddress", null)
        robot.onLost = {
            updateRobotStatus(null)
            scheduleReconnect(1000)
        }

        b.btnConnect.setOnClickListener { onConnectClicked() }
        b.btnPairGamepad.setOnClickListener {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }

        setupHoldButton(b.btnForward) { scrFwd = it; refresh() }
        setupHoldButton(b.btnBack) { scrBack = it; refresh() }
        setupHoldButton(b.btnLeft) { scrLeft = it; refresh() }
        setupHoldButton(b.btnRight) { scrRight = it; refresh() }

        b.seekSpeed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) applySpeed(progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })

        b.modeGroup.addOnButtonCheckedListener { _, id, checked ->
            if (checked) setMode(id == R.id.btnModeGamepad)
        }
        b.modeGroup.check(R.id.btnModeNormal)

        invertLR = prefs.getBoolean("invertLR", false)
        invertFB = prefs.getBoolean("invertFB", false)
        b.switchInvertLR.isChecked = invertLR
        b.switchInvertFB.isChecked = invertFB
        b.switchInvertLR.setOnCheckedChangeListener { _, on ->
            resetInputs()
            invertLR = on
            prefs.edit().putBoolean("invertLR", on).apply()
        }
        b.switchInvertFB.setOnCheckedChangeListener { _, on ->
            resetInputs()
            invertFB = on
            prefs.edit().putBoolean("invertFB", on).apply()
        }

        b.robotView.speed = speed
        b.tvSpeed.text = getString(R.string.speed_label, speed)
        updateRobotStatus(null)
        updateGamepadStatus()
    }

    override fun onStart() {
        super.onStart()
        inputManager.registerInputDeviceListener(this, null)
        updateGamepadStatus()
        tryConnectSaved()
    }

    override fun onStop() {
        super.onStop()
        inputManager.unregisterInputDeviceListener(this)
        handler.removeCallbacks(reconnect)
        resetInputs()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(keepAlive)
        handler.removeCallbacks(reconnect)
        robot.close()
    }

    private fun onConnectClicked() {
        if (!robot.isAvailable) {
            toast(R.string.bt_off)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            return
        }
        showDevicePicker()
    }

    @SuppressLint("MissingPermission")
    private fun showDevicePicker() {
        val devices = robot.bondedDevices()
        if (devices.isEmpty()) toast(R.string.no_paired)
        val items = devices.map { "${it.name ?: "?"}\n${it.address}" } + getString(R.string.pair_new)
        AlertDialog.Builder(this)
            .setTitle(R.string.pick_robot)
            .setItems(items.toTypedArray()) { _, i ->
                if (i < devices.size) connectTo(devices[i], manual = true)
                else startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
            .show()
    }

    private fun hasBtPermission() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    private fun tryConnectSaved() {
        val addr = targetAddress ?: return
        if (connecting || robot.isConnected) return
        if (!robot.isAvailable || !hasBtPermission()) {
            updateRobotStatus(null)
            scheduleReconnect()
            return
        }
        val device = robot.deviceByAddress(addr) ?: return
        connectTo(device, manual = false)
    }

    private fun scheduleReconnect(delayMs: Long = RECONNECT_MS) {
        handler.removeCallbacks(reconnect)
        if (targetAddress != null) handler.postDelayed(reconnect, delayMs)
    }

    @SuppressLint("MissingPermission")
    private fun connectTo(device: BluetoothDevice, manual: Boolean) {
        if (connecting) return
        connecting = true
        handler.removeCallbacks(reconnect)
        targetAddress = device.address
        b.btnConnect.isEnabled = false
        b.tvRobot.setText(if (manual) R.string.robot_connecting else R.string.robot_reconnecting)
        robot.connect(device) { error ->
            connecting = false
            b.btnConnect.isEnabled = true
            if (error == null) {
                prefs.edit().putString("robotAddress", device.address).apply()
                updateRobotStatus(device.name ?: device.address)
                robot.send("V$speed\n")
            } else {
                updateRobotStatus(null)
                if (manual) {
                    val why = error.message ?: error.javaClass.simpleName
                    Toast.makeText(this, getString(R.string.robot_error_detail, why), Toast.LENGTH_LONG).show()
                }
                scheduleReconnect()
            }
        }
    }

    private fun updateRobotStatus(name: String?) {
        val ok = name != null
        b.tvRobot.text = when {
            ok -> getString(R.string.robot_connected, name)
            targetAddress != null -> getString(R.string.robot_reconnecting)
            else -> getString(R.string.robot_disconnected)
        }
        b.robotView.connected = ok
    }

    private fun refresh() {
        val fb = ((if (scrFwd) 1 else 0) - (if (scrBack) 1 else 0) + keyFB + stickFB).coerceIn(-1, 1)
        val lr = ((if (scrRight) 1 else 0) - (if (scrLeft) 1 else 0) + keyLR + stickLR).coerceIn(-1, 1)
        applyMove(fb, lr)
    }

    private fun resetInputs() {
        scrFwd = false; scrBack = false; scrLeft = false; scrRight = false
        keyFB = 0; keyLR = 0; stickFB = 0; stickLR = 0
        applyMove(0, 0)
    }

    private fun applyMove(fb: Int, lr: Int) {
        val ui = Command.of(fb, lr)
        if (ui == current) return
        current = ui
        val sent = Command.of(if (invertFB) -fb else fb, if (invertLR) -lr else lr)
        robot.send(sent.code.toString())
        lastSent = sent
        handler.removeCallbacks(keepAlive)
        if (sent != Command.STOP) handler.postDelayed(keepAlive, KEEP_ALIVE_MS)
        b.robotView.command = ui
        b.tvAction.setText(ui.label)
    }

    private fun applySpeed(value: Int) {
        speed = value.coerceIn(0, 255)
        b.seekSpeed.progress = speed
        b.tvSpeed.text = getString(R.string.speed_label, speed)
        b.robotView.speed = speed
        robot.send("V$speed\n")
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupHoldButton(button: View, onChange: (Boolean) -> Unit) {
        button.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    v.isPressed = true
                    onChange(true)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                    v.isPressed = false
                    v.performClick()
                    onChange(false)
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    onChange(false)
                }
            }
            true
        }
    }

    private fun setMode(gamepad: Boolean) {
        gamepadMode = gamepad
        resetInputs()
        b.controlsPanel.visibility = if (gamepad) View.GONE else View.VISIBLE
        b.gamepadPanel.visibility = if (gamepad) View.VISIBLE else View.GONE
        updateGamepadStatus()
    }

    private fun findGamepads(): List<InputDevice> =
        InputDevice.getDeviceIds()
            .toList().mapNotNull { InputDevice.getDevice(it) }
            .filter { d ->
                !d.isVirtual && (
                    (d.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                    (d.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                )
            }

    private fun updateGamepadStatus() {
        val pad = findGamepads().firstOrNull()
        b.tvGamepad.text =
            if (pad != null) getString(R.string.gamepad_found, pad.name) else getString(R.string.gamepad_none)
    }

    override fun onInputDeviceAdded(deviceId: Int) = updateGamepadStatus()
    override fun onInputDeviceRemoved(deviceId: Int) {
        updateGamepadStatus()
        if (gamepadMode && findGamepads().isEmpty()) resetInputs()
    }
    override fun onInputDeviceChanged(deviceId: Int) = updateGamepadStatus()

    private fun isPad(source: Int) =
        (source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
        (source and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD ||
        (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK

    private fun padKey(e: KeyEvent, value: Int, vertical: Boolean) {
        val cur = if (vertical) keyFB else keyLR
        val new = when (e.action) {
            KeyEvent.ACTION_DOWN -> value
            KeyEvent.ACTION_UP -> if (cur == value) 0 else cur
            else -> cur
        }
        if (vertical) keyFB = new else keyLR = new
        refresh()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (gamepadMode && isPad(e.source)) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> { padKey(e, 1, true); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { padKey(e, -1, true); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { padKey(e, -1, false); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { padKey(e, 1, false); return true }
            }
            val down = e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0
            when (e.keyCode) {
                KeyEvent.KEYCODE_BUTTON_R1 -> {
                    if (down) applySpeed(speed + 25)
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_L1 -> {
                    if (down) applySpeed(speed - 25)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (gamepadMode &&
            e.action == MotionEvent.ACTION_MOVE &&
            (e.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        ) {

            val trigger = maxOf(
                e.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                e.getAxisValue(MotionEvent.AXIS_GAS)
            )
            if (trigger > 0.05f) {
                val v = (trigger * 255).toInt()
                if (abs(v - speed) >= 8) applySpeed(v)
            }

            val x = e.getAxisValue(MotionEvent.AXIS_HAT_X).takeIf { it != 0f }
                ?: e.getAxisValue(MotionEvent.AXIS_X)
            val y = e.getAxisValue(MotionEvent.AXIS_HAT_Y).takeIf { it != 0f }
                ?: e.getAxisValue(MotionEvent.AXIS_Y)
            val dead = 0.5f
            stickLR = if (abs(x) > dead) (if (x < 0) -1 else 1) else 0
            stickFB = if (abs(y) > dead) (if (y < 0) 1 else -1) else 0
            refresh()
            return true
        }
        return super.onGenericMotionEvent(e)
    }

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_LONG).show()

    companion object {

        private const val KEEP_ALIVE_MS = 250L

        private const val RECONNECT_MS = 3000L
    }
}
