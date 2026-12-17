package com.example.translator

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {
    private val ask = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.RECORD_AUDIO] == true)
            startForegroundService(Intent(this, TranslatorService::class.java))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(Button(this).apply {
            text = "Turn translator on"
            setOnClickListener {
                ask.launch(arrayOf(Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS))
            }
        })
    }
}
