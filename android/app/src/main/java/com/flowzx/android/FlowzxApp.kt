package com.flowzx.android

import android.app.Application
import com.flowzx.android.data.FlowzxRepository

class FlowzxApp : Application() {
    lateinit var repository: FlowzxRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = FlowzxRepository(this)
    }
}
