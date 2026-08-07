package com.dc34.imageapp.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dc34.imageapp.image.DitherAlgorithm
import com.dc34.imageapp.image.GrayscaleMode
import com.dc34.imageapp.image.ImageProcessor
import com.dc34.imageapp.serial.UsbSerialManager
import com.hoho.android.usbserial.driver.UsbSerialDriver
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(usbSerialManager: UsbSerialManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val isConnected by usbSerialManager.isConnected.collectAsState()
    val connectedDeviceName by usbSerialManager.connectedDeviceName.collectAsState()
    val logMessages by usbSerialManager.logFlow.collectAsState()
    val transferProgress by usbSerialManager.transferProgress.collectAsState()

    var availableDevices by remember { mutableStateOf<List<UsbSerialDriver>>(emptyList()) }
    var selectedDevice by remember { mutableStateOf<UsbSerialDriver?>(null) }
    var baudRate by remember { mutableIntStateOf(UsbSerialManager.DEFAULT_BAUD_RATE) }
    var lineDelayMs by remember { mutableLongStateOf(250L) }

    var selectedGrayscaleMode by remember { mutableStateOf(GrayscaleMode.LUMINANCE) }
    var selectedDitherAlgorithm by remember { mutableStateOf(DitherAlgorithm.FLOYD_STEINBERG) }

    var rawBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var croppedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var ditheredBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var payloadBytes by remember { mutableStateOf<ByteArray?>(null) }

    var isProcessingImage by remember { mutableStateOf(false) }
    var showCropDialog by remember { mutableStateOf(false) }

    // Re-dither whenever cropped bitmap, grayscaling, or dithering algorithm changes
    fun updateDitheredOutput(source: Bitmap, grayMode: GrayscaleMode, ditherAlgo: DitherAlgorithm) {
        scope.launch {
            isProcessingImage = true
            try {
                val processed = ImageProcessor.processAndDither(source, grayMode, ditherAlgo)
                ditheredBitmap = processed
                payloadBytes = ImageProcessor.imageToBytes(processed)
                usbSerialManager.log("Image dithered: [${grayMode.displayName}] + [${ditherAlgo.displayName}] (${payloadBytes?.size ?: 0} B)")
            } catch (e: Exception) {
                usbSerialManager.log("Error processing dithered image: ${e.message}")
                Toast.makeText(context, "Error processing image: ${e.localizedMessage ?: e.message}", Toast.LENGTH_LONG).show()
            } finally {
                isProcessingImage = false
            }
        }
    }

    // Helper when crop is applied
    fun applyCroppedImage(cropped: Bitmap) {
        croppedBitmap = cropped
        updateDitheredOutput(cropped, selectedGrayscaleMode, selectedDitherAlgorithm)
    }

    // Image Picker Launcher
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            scope.launch {
                isProcessingImage = true
                try {
                    val inputStream = context.contentResolver.openInputStream(uri)
                    val original = BitmapFactory.decodeStream(inputStream)
                    inputStream?.close()

                    if (original != null) {
                        rawBitmap = original
                        showCropDialog = true // Prompt crop & zoom
                    } else {
                        Toast.makeText(context, "Failed to decode selected image", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    usbSerialManager.log("Error loading image: ${e.message}")
                    Toast.makeText(context, "Error loading image: ${e.localizedMessage ?: e.message}", Toast.LENGTH_LONG).show()
                } finally {
                    isProcessingImage = false
                }
            }
        }
    }

    // Refresh available devices
    fun refreshDevices() {
        try {
            val list = usbSerialManager.getAvailableDevices()
            availableDevices = list
            if (list.isNotEmpty() && (selectedDevice == null || !list.contains(selectedDevice))) {
                selectedDevice = list.first()
            } else if (list.isEmpty()) {
                selectedDevice = null
                Toast.makeText(context, "No USB serial devices detected", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Error refreshing devices: ${e.localizedMessage ?: e.message}", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(Unit) {
        refreshDevices()
    }

    val logListState = rememberLazyListState()
    LaunchedEffect(logMessages.size) {
        if (logMessages.isNotEmpty()) {
            logListState.animateScrollToItem(logMessages.size - 1)
        }
    }

    // Image Crop & Zoom Dialog
    if (showCropDialog && rawBitmap != null) {
        ImageCropDialog(
            sourceBitmap = rawBitmap!!,
            onDismiss = { showCropDialog = false },
            onCropApplied = { cropped ->
                showCropDialog = false
                applyCroppedImage(cropped)
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "DC34 Imbadginator",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "by itseyesack",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                actions = {
                    IconButton(onClick = { refreshDevices() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh USB")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // -- USB Device Connection Section --
            Card(
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "USB Serial Device",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

                        // Status Badge
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isConnected) Color(0xFF4CAF50) else Color(0xFFE57373)
                        ) {
                            Text(
                                text = if (isConnected) "Connected" else "Disconnected",
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }

                    if (!isConnected) {
                        var expandedDevice by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(
                            expanded = expandedDevice,
                            onExpandedChange = { expandedDevice = !expandedDevice }
                        ) {
                            OutlinedTextField(
                                value = selectedDevice?.device?.productName
                                    ?: selectedDevice?.device?.deviceName
                                    ?: if (availableDevices.isEmpty()) "No USB devices found" else "Select Device",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Device") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedDevice) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = expandedDevice,
                                onDismissRequest = { expandedDevice = false }
                            ) {
                                availableDevices.forEach { driver ->
                                    val name = driver.device.productName ?: driver.device.deviceName
                                    DropdownMenuItem(
                                        text = { Text(name) },
                                        onClick = {
                                            selectedDevice = driver
                                            expandedDevice = false
                                        }
                                    )
                                }
                            }
                        }

                        // Baud rate dropdown
                        var expandedBaud by remember { mutableStateOf(false) }
                        val baudRates = listOf(1_000_000, 921_600, 460_800, 230_400, 115_200, 57_600, 9_600)
                        ExposedDropdownMenuBox(
                            expanded = expandedBaud,
                            onExpandedChange = { expandedBaud = !expandedBaud }
                        ) {
                            OutlinedTextField(
                                value = "$baudRate baud",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Baud Rate") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedBaud) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = expandedBaud,
                                onDismissRequest = { expandedBaud = false }
                            ) {
                                baudRates.forEach { rate ->
                                    DropdownMenuItem(
                                        text = { Text("$rate baud") },
                                        onClick = {
                                            baudRate = rate
                                            expandedBaud = false
                                        }
                                    )
                                }
                            }
                        }

                        // Chunk line delay dropdown
                        var expandedDelay by remember { mutableStateOf(false) }
                        val delays = listOf(100L, 200L, 250L, 300L, 500L, 1000L)
                        ExposedDropdownMenuBox(
                            expanded = expandedDelay,
                            onExpandedChange = { expandedDelay = !expandedDelay }
                        ) {
                            OutlinedTextField(
                                value = "$lineDelayMs ms",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Chunk Delay") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedDelay) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = expandedDelay,
                                onDismissRequest = { expandedDelay = false }
                            ) {
                                delays.forEach { delay ->
                                    DropdownMenuItem(
                                        text = { Text("$delay ms") },
                                        onClick = {
                                            lineDelayMs = delay
                                            expandedDelay = false
                                        }
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                selectedDevice?.let { driver ->
                                    scope.launch {
                                        try {
                                            usbSerialManager.connectToDevice(driver, baudRate)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Connection failed: ${e.message}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                } ?: run {
                                    Toast.makeText(context, "Please select a USB device first", Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = selectedDevice != null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Usb, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Connect Serial")
                        }
                    } else {
                        Text(
                            "Device: ${connectedDeviceName ?: "Unknown"}\nBaud: $baudRate",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        OutlinedButton(
                            onClick = {
                                try {
                                    usbSerialManager.disconnect()
                                    Toast.makeText(context, "Disconnected", Toast.LENGTH_SHORT).show()
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Disconnect error: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.UsbOff, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Disconnect")
                        }
                    }
                }
            }

            // -- Image Picker & Preview Section --
            Card(
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "128×128 Image Preview",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.Start)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ditheredBitmap?.let { bmp ->
                            Box(
                                modifier = Modifier
                                    .size(140.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Dithered 128x128 Preview",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } ?: Box(
                            modifier = Modifier
                                .size(140.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, Color.Gray, RoundedCornerShape(8.dp))
                                .background(Color.LightGray.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("No Image", color = Color.Gray, fontSize = 12.sp)
                        }
                    }

                    if (isProcessingImage) {
                        CircularProgressIndicator()
                    }

                    // Grayscaling & Dithering Controls
                    if (croppedBitmap != null) {
                        var expandedGray by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(
                            expanded = expandedGray,
                            onExpandedChange = { expandedGray = !expandedGray }
                        ) {
                            OutlinedTextField(
                                value = selectedGrayscaleMode.displayName,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Grayscaling Method") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedGray) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = expandedGray,
                                onDismissRequest = { expandedGray = false }
                            ) {
                                GrayscaleMode.values().forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text(mode.displayName) },
                                        onClick = {
                                            selectedGrayscaleMode = mode
                                            expandedGray = false
                                            croppedBitmap?.let {
                                                updateDitheredOutput(it, mode, selectedDitherAlgorithm)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        var expandedAlgo by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(
                            expanded = expandedAlgo,
                            onExpandedChange = { expandedAlgo = !expandedAlgo }
                        ) {
                            OutlinedTextField(
                                value = selectedDitherAlgorithm.displayName,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Dithering Algorithm") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedAlgo) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = expandedAlgo,
                                onDismissRequest = { expandedAlgo = false }
                            ) {
                                DitherAlgorithm.values().forEach { algo ->
                                    DropdownMenuItem(
                                        text = { Text(algo.displayName) },
                                        onClick = {
                                            selectedDitherAlgorithm = algo
                                            expandedAlgo = false
                                            croppedBitmap?.let {
                                                updateDitheredOutput(it, selectedGrayscaleMode, algo)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { photoPickerLauncher.launch("image/*") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (ditheredBitmap == null) "Select Image" else "Change Image")
                        }

                        if (rawBitmap != null) {
                            OutlinedButton(
                                onClick = { showCropDialog = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Crop, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Crop & Zoom")
                            }
                        }
                    }
                }
            }

            // -- Action Controls & Progress Section --
            if (transferProgress != null) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val currentChunk = ((transferProgress ?: 0f) * ImageProcessor.NUM_CHUNKS).toInt()
                    Text(
                        "Sending Chunks: $currentChunk / ${ImageProcessor.NUM_CHUNKS} (${((transferProgress ?: 0f) * 100).toInt()}%)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    LinearProgressIndicator(
                        progress = { transferProgress ?: 0f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = {
                        payloadBytes?.let { bytes ->
                            scope.launch {
                                try {
                                    usbSerialManager.sendImage(bytes, lineDelayMs = lineDelayMs)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Error sending image: ${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        } ?: run {
                            Toast.makeText(context, "No image payload ready", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = isConnected && payloadBytes != null && transferProgress == null,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Send Image")
                }

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            try {
                                usbSerialManager.clearImage()
                            } catch (e: Exception) {
                                Toast.makeText(context, "Error clearing image: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    enabled = isConnected && transferProgress == null,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Clear Image")
                }
            }

            // -- Serial Terminal Logs --
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Serial Console Logs",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = { usbSerialManager.clearLogs() },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                Icons.Default.ClearAll,
                                contentDescription = "Clear Logs",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = Color(0xFF1E1E1E),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        LazyColumn(
                            state = logListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp)
                        ) {
                            items(logMessages) { msg ->
                                val color = when {
                                    msg.contains("[ERROR]") -> Color(0xFFFF5252)
                                    msg.contains("[WARN]") -> Color(0xFFFFD740)
                                    msg.contains("[OK]") -> Color(0xFF69F0AE)
                                    else -> Color(0xFFE0E0E0)
                                }
                                Text(
                                    text = msg,
                                    color = color,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
