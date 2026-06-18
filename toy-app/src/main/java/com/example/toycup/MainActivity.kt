package com.example.toycup

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.toycup.ble.ToyCupBleServer
import com.example.toycup.model.DeviceState
import com.example.toycup.model.SensorData
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private lateinit var bleServer: ToyCupBleServer
    private var isAdvertising = false

    // UI
    private lateinit var btnToggle: Button
    private lateinit var btnRandomize: Button
    private lateinit var tvState: TextView
    private lateinit var tvBattery: TextView
    private lateinit var tvFreq: TextView
    private lateinit var tvAvgIntensity: TextView
    private lateinit var tvPeakIntensity: TextView
    private lateinit var tvCount: TextView

    private var currentState = DeviceState(
        isRunning = false,
        batteryPercent = 100,
        errorCode = 0
    )

    private var currentSensor = SensorData(
        contractionFreq = 0,
        avgIntensity = 0f,
        peakIntensity = 0f,
        contractionCount = 0
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bleServer = (application as ToyCupApplication).bleServer

        btnToggle = findViewById(R.id.btnToggleAdvertise)
        btnRandomize = findViewById(R.id.btnRandomize)
        tvState = findViewById(R.id.tvState)
        tvBattery = findViewById(R.id.tvBattery)
        tvFreq = findViewById(R.id.tvFreq)
        tvAvgIntensity = findViewById(R.id.tvAvgIntensity)
        tvPeakIntensity = findViewById(R.id.tvPeakIntensity)
        tvCount = findViewById(R.id.tvCount)

        updateUI()

        btnToggle.setOnClickListener {
            toggleAdvertise()
        }

        btnRandomize.setOnClickListener {
            randomizeSensorData()
        }

        checkPermissions()
    }

    private fun checkPermissions() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.BLUETOOTH_ADVERTISE)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 1001)
        }
    }

    private fun toggleAdvertise() {
        if (isAdvertising) {
            bleServer.stopAdvertise()
            isAdvertising = false
            btnToggle.text = getString(R.string.start_advertising)
        } else {
            bleServer.startAdvertise()
            isAdvertising = true
            btnToggle.text = getString(R.string.stop_advertising)
        }
    }

    private fun randomizeSensorData() {
        // Generate random simulated sensor data
        val freq = Random.nextInt(30, 150)  // 30-150 contractions per minute
        val avg = Random.nextFloat() * 80 + 10  // 10-90
        val peak = avg + Random.nextFloat() * (100 - avg)  // peak >= avg
        val count = currentSensor.contractionCount + Random.nextInt(1, 5)  // add 1-4 contractions

        currentSensor = currentSensor.copy(
            contractionFreq = freq,
            avgIntensity = avg,
            peakIntensity = peak,
            contractionCount = count
        )
        // Update device state running if we have contractions
        if (freq > 0) {
            currentState = currentState.copy(isRunning = true)
        }
        // Push update via BLE
        bleServer.updateDeviceState(currentState)
        bleServer.updateSensorData(currentSensor)
        updateUI()
    }

    private fun updateUI() {
        tvState.text = if (currentState.isRunning) getString(R.string.running) else getString(R.string.stopped)
        tvBattery.text = "${currentState.batteryPercent}%"
        tvFreq.text = getString(R.string.frequency, currentSensor.contractionFreq)
        tvAvgIntensity.text = getString(R.string.avg_intensity, currentSensor.avgIntensity)
        tvPeakIntensity.text = getString(R.string.peak_intensity, currentSensor.peakIntensity)
        tvCount.text = getString(R.string.contraction_count, currentSensor.contractionCount)
    }

    override fun onDestroy() {
        super.onDestroy()
        bleServer.stopAdvertise()
    }
}