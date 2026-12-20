package com.xingheyuzhuan.shiguangschedule.data.sync

/**
 * 导入扩展点：适配脚本导入课程成功后，可登记"自动同步目标"。
 *
 * - Android 端由 `GuetImportSyncTargetHandler` 实现（GUET 专版）；
 * - 桌面端/未注册时该扩展点为空，脚本调用不会产生副作用。
 *
 * @param tableId 课程表 ID（由 bridge 侧提供，脚本无需知道）
 * @param semesterId 教务系统的学期 ID（脚本提供）
 * @param baseUrl 取数入口地址（校内直连或 WebVPN 前缀地址，脚本提供）
 * @param adapterId 适配器标识（例如 GUET）
 * @param adapterName 适配器显示名
 */
interface ImportSyncTargetHandler {
    fun onSyncTargetRecorded(
        tableId: String,
        semesterId: String?,
        baseUrl: String?,
        adapterId: String?,
        adapterName: String?
    )
}

/**
 * 全局注册表：平台层在 DI 初始化时注册实现（本专版由 `GuetImportSyncTargetHandler` 在 init 中注册）。
 *
 * 之所以不用 DI 直接查找：Koin 编译器插件会对 commonMain 中的 `get<T>()` 做编译期校验，
 * 而桌面端并不提供该实现的定义，会导致跨平台编译失败。注册表方式对两端都安全：
 * 未注册即为空操作。
 */
object ImportSyncTargetRegistry {
    @Volatile
    var handler: ImportSyncTargetHandler? = null
}

/**
 * 凭据采集扩展点（GUET 专版，**仅用户明确同意后**由适配脚本调用）。
 *
 * 平台实现负责用 Android Keystore 加密后落盘，供"会话过期自动重登"使用；
 * 未注册时为空操作，桌面端/未同意时不会保存任何东西。
 */
interface CredentialCaptureHandler {
    fun onCredentialsCaptured(username: String, password: String)
    fun onCredentialsCleared()
}

object CredentialCaptureRegistry {
    @Volatile
    var handler: CredentialCaptureHandler? = null
}
