package com.xingheyuzhuan.shiguangschedule.data.guet

import android.util.Log
import com.xingheyuzhuan.shiguangschedule.data.sync.ImportSyncTargetHandler
import com.xingheyuzhuan.shiguangschedule.data.sync.ImportSyncTargetRegistry
import org.koin.core.annotation.Single

/**
 * GUET 专版：接收适配脚本登记的自动同步目标。
 *
 * 脚本在导入成功后调用 `shiguangBridgePromise.saveSyncTarget(...)`，
 * 由 [com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web.WebBridgeHandler]
 * 转发到这里落盘，供 [GuetAutoSyncWorker] 周期任务使用。
 *
 * 构造时（Koin `createdAtStart`）把自身注册进 [ImportSyncTargetRegistry]，
 * 这样公共层无需依赖 DI 即可回调本平台实现。
 */
@Single(createdAtStart = true)
class GuetImportSyncTargetHandler(
    private val store: GuetSyncStore
) : ImportSyncTargetHandler {

    init {
        ImportSyncTargetRegistry.handler = this
        Log.d(TAG, "已注册自动同步目标处理器")
    }

    override fun onSyncTargetRecorded(
        tableId: String,
        semesterId: String?,
        baseUrl: String?,
        adapterId: String?,
        adapterName: String?
    ) {
        Log.d(TAG, "登记自动同步目标: table=$tableId semester=$semesterId base=$baseUrl adapter=$adapterId")
        store.upsert(
            GuetSyncStore.Target(
                tableId = tableId,
                semesterId = semesterId,
                baseUrl = baseUrl,
                adapterId = adapterId,
                adapterName = adapterName,
                enabled = true
            )
        )
    }

    private companion object {
        const val TAG = "GuetSyncTarget"
    }
}
