package io.github.horse3903.airdeck.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.util.UUID

/**
 * A throwaway echo server for measuring Bluetooth latency from the PC. The PC sends small packets over a classic
 * Bluetooth serial link and this answers each one straight away, so the PC can time the round trip.
 * It is not part of the controller connection.
 */
object BluetoothLatencyTest {
    val SERVICE_UUID: UUID = UUID.fromString("7f6d2a10-5b1c-4c1e-9d2a-41697244636b")
    private const val TAG = "BluetoothLatencyTest"

    data class Status(val listening: Boolean = false, val connected: Boolean = false, val echoed: Long = 0, val message: String = "")

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    @Volatile
    private var server: BluetoothServerSocket? = null
    private var worker: Thread? = null

    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        if (worker?.isAlive == true) return
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _status.value = Status(message = "Bluetooth is off or missing")
            return
        }
        val socketServer = try {
            adapter.listenUsingRfcommWithServiceRecord("AirDeck latency test", SERVICE_UUID)
        } catch (e: Exception) {
            _status.value = Status(message = "Could not listen: ${e.message}")
            return
        }
        server = socketServer
        _status.value = Status(listening = true, message = "Waiting for the PC")
        worker = Thread {
            try {
                while (true) {
                    val client = socketServer.accept()
                    _status.value = Status(listening = true, connected = true, message = "PC connected")
                    var echoed = 0L
                    try {
                        val input = client.inputStream
                        val output = client.outputStream
                        val buffer = ByteArray(256)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            output.flush()
                            echoed++
                            if (echoed % 25 == 0L) _status.value = Status(listening = true, connected = true, echoed = echoed, message = "Echoing")
                        }
                    } catch (e: IOException) {
                        Log.d(TAG, "Client closed: ${e.message}")
                    } finally {
                        try {
                            client.close()
                        } catch (_: IOException) {
                        }
                    }
                    _status.value = Status(listening = true, echoed = echoed, message = "Waiting for the PC, last run echoed $echoed")
                }
            } catch (e: IOException) {
                Log.d(TAG, "Stopped: ${e.message}")
            }
        }.also {
            it.isDaemon = true
            it.start()
        }
    }

    fun stop() {
        try {
            server?.close()
        } catch (_: IOException) {
        }
        server = null
        worker = null
        _status.value = Status(message = "Stopped")
    }
}
