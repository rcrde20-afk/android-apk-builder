
package com.example.sampleapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(60, 100, 60, 60)
        }

        val statusText = TextView(this).apply {
            text = "Downloading AI Eye Model..."
            textSize = 18f
        }
        layout.addView(statusText)

        // Automatically download face_landmarker.task on first launch
        val modelFile = File(filesDir, "face_landmarker.task")
        if (!modelFile.exists()) {
            thread {
                try {
                    val url = URL("https://googleapis.com")
                    modelFile.writeBytes(url.readBytes())
                    runOnUiThread { statusText.text = "AI Model Ready! Complete steps 1-3 below:" }
                } catch (e: Exception) {
                    runOnUiThread { statusText.text = "Download failed. Connect to Wi-Fi and reopen app." }
                }
            }
        } else {
            statusText.text = "AI Model Ready! Complete steps 1-3 below:"
        }

        val camBtn = Button(this).apply {
            text = "1. Grant Camera Permission"
            setOnClickListener {
                ActivityCompat.requestPermissions(this@MainActivity, arrayOf(Manifest.permission.CAMERA), 101)
            }
        }

        val overlayBtn = Button(this).apply {
            text = "2. Allow Floating Cursor Overlay"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }

        val accBtn = Button(this).apply {
            text = "3. Turn On Eye Cursor Service"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        layout.addView(camBtn)
        layout.addView(overlayBtn)
        layout.addView(accBtn)
        setContentView(layout)
    }
}

