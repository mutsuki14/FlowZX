package com.flowzx.android

import android.app.Application
import android.content.res.Configuration
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.i18n.I18n

class FlowzxApp : Application() {
    /** 惰性创建：测速用的 :probe 进程也会实例化 Application，但不能去读写同一份 DataStore。 */
    val repository: FlowzxRepository by lazy { FlowzxRepository(this) }

    override fun onCreate() {
        super.onCreate()
        I18n.init(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        I18n.refresh(this)
    }
}
