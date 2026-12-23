package com.flowzx.android

import android.app.Application
import com.flowzx.android.data.FlowzxRepository

class FlowzxApp : Application() {
    /** 惰性创建：测速用的 :probe 进程也会实例化 Application，但不能去读写同一份 DataStore。 */
    val repository: FlowzxRepository by lazy { FlowzxRepository(this) }
}
