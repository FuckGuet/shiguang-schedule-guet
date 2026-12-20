package com.xingheyuzhuan.shiguangschedule.data.guet

import android.util.Log
import com.xingheyuzhuan.shiguangschedule.data.sync.CredentialCaptureHandler
import com.xingheyuzhuan.shiguangschedule.data.sync.CredentialCaptureRegistry
import org.koin.core.annotation.Single

/**
 * GUET 专版：接收适配脚本在用户同意后提交的学号/密码，交给 [GuetCredentialStore] 加密保存。
 *
 * 构造时（Koin `createdAtStart`）注册进 [CredentialCaptureRegistry]，
 * 公共层无需依赖 DI 即可回调本平台实现。
 */
@Single(createdAtStart = true)
class GuetCredentialHandler(
    private val store: GuetCredentialStore
) : CredentialCaptureHandler {

    init {
        CredentialCaptureRegistry.handler = this
        Log.d(TAG, "已注册凭据采集处理器（存储可用：${store.has()}）")
    }

    override fun onCredentialsCaptured(username: String, password: String) {
        store.save(username, password)
        Log.d(TAG, "已按用户同意保存凭据")
    }

    override fun onCredentialsCleared() {
        store.clear()
    }

    private companion object {
        const val TAG = "GuetCredentialHandler"
    }
}
