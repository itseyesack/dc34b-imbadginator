package com.dc34.imageapp.serial

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import android.widget.Toast
import com.dc34.imageapp.image.ImageProcessor
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException

class UsbSerialManager(private val context: Context) {

    companion object {
        private const val TAG = "UsbSerialManager"
        private const val ACTION_USB_PERMISSION = "com.dc34.imageapp.USB_PERMISSION"
        const val DEFAULT_BAUD_RATE = 1_000_000
        const val SERIAL_TIMEOUT_MS = 4000
        const val RETRY_DELAY_MS = 500L
        const val MAX_RETRIES = 4
    }

    private val usbManager: UsbManager =
        context.getSystemService(Context.USB_SERVICE) as UsbManager

    private var serialPort: UsbSerialPort? = null

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _connectedDeviceName = MutableStateFlow<String?>(null)
    val connectedDeviceName: StateFlow<String?> = _connectedDeviceName.asStateFlow()

    private val _logFlow = MutableStateFlow<List<String>>(emptyList())
    val logFlow: StateFlow<List<String>> = _logFlow.asStateFlow()

    private val _transferProgress = MutableStateFlow<Float?>(null) // null when not transferring
    val transferProgress: StateFlow<Float?> = _transferProgress.asStateFlow()

    @Volatile
    private var permissionCallback: ((Boolean) -> Unit)? = null

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            try {
                if (intent?.action == ACTION_USB_PERMISSION) {
                    synchronized(this) {
                        val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                        }
                        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                        log("USB Permission callback: granted=$granted for ${device?.deviceName}")
                        permissionCallback?.invoke(granted)
                        permissionCallback = null
                    }
                } else if (intent?.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                    log("USB device detached")
                    disconnect()
                }
            } catch (e: Exception) {
                log("Error in USB receiver: ${e.message}")
            }
        }
    }

    init {
        try {
            val filter = IntentFilter().apply {
                addAction(ACTION_USB_PERMISSION)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(usbReceiver, filter)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error registering USB receiver", e)
        }
    }

    fun unregister() {
        try {
            context.unregisterReceiver(usbReceiver)
        } catch (_: Exception) {}
    }

    fun log(msg: String) {
        Log.d(TAG, msg)
        _logFlow.value = _logFlow.value.takeLast(100) + msg
    }

    fun clearLogs() {
        _logFlow.value = emptyList()
    }

    private suspend fun showToast(msg: String, duration: Int = Toast.LENGTH_SHORT) {
        withContext(Dispatchers.Main) {
            try {
                Toast.makeText(context, msg, duration).show()
            } catch (_: Exception) {}
        }
    }

    fun getAvailableDevices(): List<UsbSerialDriver> {
        return try {
            UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        } catch (e: Exception) {
            log("Error getting available devices: ${e.message}")
            emptyList()
        }
    }

    suspend fun connectToDevice(driver: UsbSerialDriver, baudRate: Int = DEFAULT_BAUD_RATE): Boolean =
        withContext(Dispatchers.IO) {
            try {
                if (driver.ports.isEmpty()) {
                    log("Error: USB driver has no ports available")
                    showToast("USB device has no available serial ports")
                    return@withContext false
                }

                val device = driver.device
                if (!usbManager.hasPermission(device)) {
                    log("Requesting USB permission for ${device.deviceName}...")
                    showToast("Requesting USB permission...")
                    val granted = requestUsbPermission(device)
                    if (!granted) {
                        log("USB permission denied by user")
                        showToast("USB permission denied", Toast.LENGTH_LONG)
                        return@withContext false
                    }
                }

                val connection = usbManager.openDevice(device)
                    ?: run {
                        log("Failed to open USB device connection (openDevice returned null)")
                        showToast("Failed to open USB device connection", Toast.LENGTH_LONG)
                        return@withContext false
                    }

                val port = driver.ports[0]
                port.open(connection)
                port.setParameters(
                    baudRate,
                    UsbSerialPort.DATABITS_8,
                    UsbSerialPort.STOPBITS_1,
                    UsbSerialPort.PARITY_NONE
                )
                try {
                    port.dtr = true
                    port.rts = true
                } catch (e: Exception) {
                    log("Note: DTR/RTS set failed: ${e.message}")
                }
                serialPort = port
                _isConnected.value = true
                val devName = device.productName ?: device.deviceName
                _connectedDeviceName.value = devName
                log("Connected to $devName at $baudRate baud")
                showToast("Connected to $devName")
                return@withContext true
            } catch (e: Throwable) {
                val errorMsg = e.localizedMessage ?: e.message ?: "Unknown error"
                log("Connection error: $errorMsg")
                showToast("Connection failed: $errorMsg", Toast.LENGTH_LONG)
                disconnect()
                return@withContext false
            }
        }

    private suspend fun requestUsbPermission(device: UsbDevice): Boolean =
        withContext(Dispatchers.Main) {
            kotlin.coroutines.suspendCoroutine { continuation ->
                var resumed = false
                permissionCallback = { granted ->
                    if (!resumed) {
                        resumed = true
                        continuation.resumeWith(Result.success(granted))
                    }
                }

                try {
                    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        PendingIntent.FLAG_MUTABLE
                    } else {
                        0
                    }
                    // MUST be an explicit Intent with package set on Android 14+
                    val permissionIntent = PendingIntent.getBroadcast(
                        context,
                        0,
                        Intent(ACTION_USB_PERMISSION).apply {
                            setPackage(context.packageName)
                        },
                        flags
                    )
                    usbManager.requestPermission(device, permissionIntent)
                } catch (e: Exception) {
                    log("Error requesting USB permission: ${e.message}")
                    if (!resumed) {
                        resumed = true
                        continuation.resumeWith(Result.success(false))
                    }
                }
            }
        }

    fun disconnect() {
        try {
            serialPort?.close()
        } catch (_: Exception) {}
        serialPort = null
        _isConnected.value = false
        _connectedDeviceName.value = null
        _transferProgress.value = null
        log("Disconnected")
    }

    /**
     * High-performance buffered line reader for USB Serial endpoints with detailed diagnostics.
     */
    private inner class SerialLineReader(private val port: UsbSerialPort) {
        private val rxBuffer = ByteArray(2048)
        private var rxHead = 0
        private var rxTail = 0

        fun purge() {
            var totalPurged = 0
            rxHead = 0
            rxTail = 0
            try {
                val buf = ByteArray(512)
                var read: Int
                do {
                    read = port.read(buf, 10)
                    if (read > 0) totalPurged += read
                } while (read > 0)
            } catch (_: Exception) {}
            if (totalPurged > 0) {
                log("[SERIAL PURGE] Drained $totalPurged stale bytes from USB RX endpoint")
            }
        }

        fun readLine(timeoutMs: Int): String {
            val sb = StringBuilder()
            val startTime = System.currentTimeMillis()

            while (System.currentTimeMillis() - startTime < timeoutMs) {
                // Process bytes already buffered in memory
                while (rxHead < rxTail) {
                    val b = rxBuffer[rxHead++]
                    val ch = (b.toInt() and 0xFF).toChar()
                    if (ch == '\n') {
                        val line = sb.toString().trim()
                        if (line.isNotEmpty()) {
                            val elapsed = System.currentTimeMillis() - startTime
                            log("[SERIAL RX] Completed line in ${elapsed}ms: '$line'")
                            return line
                        }
                        sb.clear() // skip blank lines (\r\n)
                    } else if (ch != '\r') {
                        sb.append(ch)
                    }
                }

                // Buffer empty, perform USB bulk transfer read
                rxHead = 0
                rxTail = 0
                val remainingMs = (timeoutMs - (System.currentTimeMillis() - startTime)).toInt().coerceAtLeast(10)
                val readLen = try {
                    port.read(rxBuffer, remainingMs)
                } catch (e: Exception) {
                    log("[SERIAL RX ERROR] port.read exception: ${e.message}")
                    -1
                }
                if (readLen > 0) {
                    rxTail = readLen
                } else if (readLen <= 0) {
                    try {
                        Thread.sleep(5)
                    } catch (_: InterruptedException) {}
                }
            }
            val partial = sb.toString().trim()
            val totalElapsed = System.currentTimeMillis() - startTime
            if (partial.isNotEmpty()) {
                log("[SERIAL RX TIMEOUT] Timed out after ${totalElapsed}ms with partial line: '$partial'")
            } else {
                log("[SERIAL RX TIMEOUT] Timed out after ${totalElapsed}ms with no data received")
            }
            return partial
        }
    }

    /**
     * Read lines from serial port, skipping local echos ("[console] ...") and device debug/log output,
     * until a recognized response token ("OK", "SUCCESS", "CLEAR", "ERR") is received or timeout occurs.
     */
    private fun readResponseToken(
        reader: SerialLineReader,
        timeoutMs: Int,
        expectedTokens: Set<String>
    ): String {
        val startTime = System.currentTimeMillis()
        while (System.currentTimeMillis() - startTime < timeoutMs) {
            val remainingMs = (timeoutMs - (System.currentTimeMillis() - startTime)).toInt().coerceAtLeast(50)
            val line = reader.readLine(remainingMs)
            if (line.isEmpty()) {
                continue
            }
            if (line.startsWith("[console]")) {
                log("Skipping echo: ${line.take(40)}...")
                continue
            }
            if (expectedTokens.contains(line) || line == "ERR") {
                return line
            }
            log("Device log: $line")
        }
        return ""
    }

    suspend fun sendImage(
        payloadBytes: ByteArray,
        lineDelayMs: Long = 250L,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val port = serialPort ?: run {
                log("Error: Not connected to serial port")
                showToast("Not connected to serial port")
                return@withContext false
            }

            val reader = SerialLineReader(port)
            val totalChunks = ImageProcessor.NUM_CHUNKS
            val chunks = Array(totalChunks) { i ->
                val start = i * ImageProcessor.CHUNK_DATA_SIZE
                val end = start + ImageProcessor.CHUNK_DATA_SIZE
                payloadBytes.copyOfRange(start, end)
            }

            log("Sending $totalChunks chunks (delay: ${lineDelayMs}ms)...")
            showToast("Starting image send ($totalChunks chunks)...")
            _transferProgress.value = 0f

            reader.purge()

            for (idx in 0 until totalChunks) {
                val chunkCmd = ImageProcessor.formatChunkCommand(idx, chunks[idx])
                val cmdBytes = chunkCmd.toByteArray(Charsets.US_ASCII)

                var chunkSuccess = false

                for (attempt in 0..MAX_RETRIES) {
                    try {
                        if (attempt > 0) {
                            log("[RETRY] Chunk ${idx + 1}/$totalChunks (attempt ${attempt + 1}/${MAX_RETRIES + 1})...")
                            reader.purge()
                        }
                        log("[SERIAL TX] Writing Chunk ${idx + 1}/$totalChunks (${cmdBytes.size} bytes): '${chunkCmd.trim()}'")
                        port.write(cmdBytes, SERIAL_TIMEOUT_MS)
                        val response = readResponseToken(
                            reader,
                            SERIAL_TIMEOUT_MS,
                            setOf("OK", "SUCCESS")
                        )

                        if (response == "SUCCESS") {
                            log("[OK] Chunk ${idx + 1}/$totalChunks -> SUCCESS — Transfer Complete!")
                            _transferProgress.value = 1.0f
                            onProgress(totalChunks, totalChunks)
                            showToast("Image transferred successfully!", Toast.LENGTH_SHORT)
                            return@withContext true
                        } else if (response == "OK") {
                            log("[OK] Chunk ${idx + 1}/$totalChunks -> OK")
                            chunkSuccess = true
                            break
                        } else if (response == "ERR") {
                            log("[WARN] Chunk ${idx + 1}/$totalChunks returned ERR (retry ${attempt + 1}/$MAX_RETRIES)")
                        } else {
                            log("[WARN] Chunk ${idx + 1}/$totalChunks unexpected response '$response' (retry ${attempt + 1}/$MAX_RETRIES)")
                        }
                    } catch (e: Exception) {
                        log("[WARN] Chunk ${idx + 1}/$totalChunks read/write exception: ${e.message}")
                    }

                    if (attempt < MAX_RETRIES) {
                        kotlinx.coroutines.delay(RETRY_DELAY_MS)
                    }
                }

                if (!chunkSuccess) {
                    log("[ERROR] Chunk ${idx + 1}/$totalChunks failed after $MAX_RETRIES retries")
                    _transferProgress.value = null
                    showToast("Transfer failed at chunk ${idx + 1}/$totalChunks", Toast.LENGTH_LONG)
                    return@withContext false
                }

                val progress = (idx + 1).toFloat() / totalChunks
                _transferProgress.value = progress
                onProgress(idx + 1, totalChunks)

                if (lineDelayMs > 0) {
                    kotlinx.coroutines.delay(lineDelayMs)
                }
            }

            log("All chunks sent")
            _transferProgress.value = null
            showToast("All image chunks sent successfully!")
            return@withContext true
        } catch (e: Throwable) {
            val errorMsg = e.localizedMessage ?: e.message ?: "Unknown error"
            log("[ERROR] Send image error: $errorMsg")
            _transferProgress.value = null
            showToast("Error sending image: $errorMsg", Toast.LENGTH_LONG)
            return@withContext false
        }
    }

    suspend fun clearImage(): Boolean = withContext(Dispatchers.IO) {
        try {
            val port = serialPort ?: run {
                log("Error: Not connected to serial port")
                showToast("Not connected to serial port")
                return@withContext false
            }

            val reader = SerialLineReader(port)
            val cmd = ImageProcessor.formatClearCommand()
            val cmdBytes = cmd.toByteArray(Charsets.US_ASCII)
            log("Sending image clear command...")
            showToast("Sending clear command...")

            reader.purge()

            for (attempt in 0..MAX_RETRIES) {
                try {
                    if (attempt > 0) {
                        reader.purge()
                    }
                    port.write(cmdBytes, SERIAL_TIMEOUT_MS)
                    val response = readResponseToken(
                        reader,
                        SERIAL_TIMEOUT_MS,
                        setOf("CLEAR", "OK", "SUCCESS")
                    )

                    if (response == "CLEAR" || response == "OK" || response == "SUCCESS") {
                        log("[OK] Clear acknowledged: $response")
                        showToast("Image cleared successfully!")
                        return@withContext true
                    } else {
                        log("[WARN] Clear response '$response', retry ${attempt + 1}/$MAX_RETRIES")
                    }
                } catch (e: Exception) {
                    log("[WARN] Clear exception: ${e.message}")
                }
                if (attempt < MAX_RETRIES) {
                    kotlinx.coroutines.delay(RETRY_DELAY_MS)
                }
            }

            log("[ERROR] Clear failed after retries")
            showToast("Clear image failed", Toast.LENGTH_LONG)
            return@withContext false
        } catch (e: Throwable) {
            val errorMsg = e.localizedMessage ?: e.message ?: "Unknown error"
            log("[ERROR] Clear image error: $errorMsg")
            showToast("Error clearing image: $errorMsg", Toast.LENGTH_LONG)
            return@withContext false
        }
    }
}
