package com.example.robotcontrol

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors

class BluetoothRobot(private val adapter: BluetoothAdapter?) {

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var output: OutputStream? = null

    var onLost: (() -> Unit)? = null

    val isConnected: Boolean get() = socket?.isConnected == true && output != null
    val isAvailable: Boolean get() = adapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun bondedDevices(): List<BluetoothDevice> = adapter?.bondedDevices?.toList() ?: emptyList()

    fun deviceByAddress(address: String): BluetoothDevice? =
        try { adapter?.getRemoteDevice(address) } catch (e: IllegalArgumentException) { null }

    fun connect(device: BluetoothDevice, onResult: (Throwable?) -> Unit) {
        io.execute {
            val error: Throwable? = try {
                closeQuietly()
                val s = openSocket(device)
                socket = s
                output = s.outputStream
                startReader(s)
                null
            } catch (e: Exception) {
                closeQuietly()
                e
            }
            main.post { onResult(error) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openSocket(device: BluetoothDevice): BluetoothSocket {
        try { adapter?.cancelDiscovery() } catch (e: SecurityException) { }
        val makers = listOf<() -> BluetoothSocket>(
            { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            {
                device.javaClass
                    .getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    .invoke(device, 1) as BluetoothSocket
            }
        )
        var last: Exception? = null
        for (make in makers) {
            var s: BluetoothSocket? = null
            try {
                s = make()
                s.connect()
                return s
            } catch (e: Exception) {
                last = e
                try { s?.close() } catch (c: IOException) { }
                Thread.sleep(300)
            }
        }
        throw last ?: IOException("No se pudo abrir el socket")
    }

    private fun startReader(s: BluetoothSocket) {
        Thread {
            try {
                val input = s.inputStream
                val buf = ByteArray(64)
                while (input.read(buf) >= 0) {  }
            } catch (e: IOException) {

            }
            if (socket === s) {
                closeQuietly()
                main.post { onLost?.invoke() }
            }
        }.apply { isDaemon = true; start() }
    }

    fun send(text: String) {
        val out = output ?: return
        io.execute {
            try {
                out.write(text.toByteArray())
                out.flush()
            } catch (e: IOException) {
                val wasConnected = socket != null
                closeQuietly()
                if (wasConnected) main.post { onLost?.invoke() }
            }
        }
    }

    fun close() {
        io.execute { closeQuietly() }
        io.shutdown()
    }

    private fun closeQuietly() {
        val s = socket
        socket = null
        output = null
        try { s?.close() } catch (e: IOException) { }
    }

    companion object {

        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
