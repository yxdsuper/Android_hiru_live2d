package com.example.toycup

import android.app.Application
import com.example.toycup.ble.ToyCupBleServer

class ToyCupApplication : Application() {
    lateinit var bleServer: ToyCupBleServer

    override fun onCreate() {
        super.onCreate()
        bleServer = ToyCupBleServer(this)
    }
}