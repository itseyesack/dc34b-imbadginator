package com.dc34.imageapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.dc34.imageapp.serial.UsbSerialManager
import com.dc34.imageapp.ui.screens.MainScreen
import com.dc34.imageapp.ui.theme.DC34ImageTheme

class MainActivity : ComponentActivity() {

    private lateinit var usbSerialManager: UsbSerialManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbSerialManager = UsbSerialManager(this)

        setContent {
            DC34ImageTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(usbSerialManager = usbSerialManager)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        usbSerialManager.unregister()
        usbSerialManager.disconnect()
    }
}
