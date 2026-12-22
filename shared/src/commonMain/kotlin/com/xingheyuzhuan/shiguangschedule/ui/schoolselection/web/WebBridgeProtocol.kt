package com.xingheyuzhuan.shiguangschedule.ui.schoolselection.web

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 全局 JSON 序列化配置
 */
val bridgeJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

/**
 * JS 与 Native 通信统一调用的消息外壳
 */
@Serializable
data class JsBridgeMessage(
    @SerialName("action") val action: String,
    @SerialName("callbackId") val callbackId: String? = null,
    @SerialName("payload") val payload: String? = null
)

// =========================================================================
// JS 接口 Payload 参数载荷定义
// =========================================================================

@Serializable
data class ShowToastPayload(
    val message: String
)

@Serializable
data class ShowAlertPayload(
    val titleText: String,
    val contentText: String,
    val confirmText: String? = null
)

@Serializable
data class ShowPromptPayload(
    val titleText: String,
    val tipText: String,
    val defaultText: String = "",
    val validatorJsFunction: String? = null
)

@Serializable
data class ShowSingleSelectionPayload(
    val titleText: String,
    val itemsJsonString: String,
    val defaultSelectedIndex: Int = -1
)

@Serializable
data class SaveCoursesPayload(
    val coursesJsonString: String
)

@Serializable
data class SaveConfigPayload(
    val configJsonString: String
)

@Serializable
data class SaveTimeSlotsPayload(
    val timeSlotsJsonString: String
)

@Serializable
data class SaveComboSchedulePayload(
    val comboScheduleJsonString: String
)

/**
 * 自动同步目标登记载荷（GUET 专版扩展）。
 * 适配脚本在导入成功后调用，用于让 App 后续自动刷新该课表。
 */
@Serializable
data class SaveSyncTargetPayload(
    val semesterId: String? = null,
    val baseUrl: String? = null,
    val adapterId: String? = null,
    val adapterName: String? = null
)

/**
 * 凭据采集载荷（GUET 专版扩展）。
 * **只在用户明确同意**（脚本弹窗确认）后调用；平台侧用 Keystore 加密保存。
 */
@Serializable
data class SaveCredentialPayload(
    val username: String? = null,
    val password: String? = null,
    val clear: Boolean = false
)

/**
 * 设置当前导入目标课表（GUET 专版扩展，供"静默自动导入"使用）。
 * 脚本在自动重跑时用它把 localStorage 里记住的课表 ID 回填给原生侧。
 */
@Serializable
data class SetImportTablePayload(
    val tableId: String? = null
)

/**
 * 查询"当前页面是否应触发静默自动导入"（GUET 专版扩展）。
 * 配置保存在原生侧：localStorage 按源隔离，跨域（门户 → 教务）会失效。
 */
@Serializable
data class AutoImportQueryPayload(
    val url: String? = null
)

// =========================================================================
// Helper 工具函数
// =========================================================================

/**
 * 构造响应 JS 端 Promise 的执行脚本
 *
 * @param callbackId 消息唯一下发 ID
 * @param isSuccess 是否成功响应 (true: resolve, false: reject)
 * @param resultRawJs 原生 JS 字符串或 JSON 对象字面量
 */
fun buildJsCallbackScript(callbackId: String, isSuccess: Boolean, resultRawJs: String): String {
    return "window._shiguangNativeCallback('$callbackId', $isSuccess, $resultRawJs);"
}

// =========================================================================
// JS 端抹平与挂载初始化脚本
// =========================================================================

val JS_BRIDGE_INIT = """
(function() {
    if (window._shiguangBridgeInjected) return;
    window._shiguangBridgeInjected = true;

    var callbacks = {};
    var callbackCounter = 0;

    /**
     * 动态获取当前可用的 Native 发送管道
     * 不在初始化时死板锁定，避免空网站/初始化极早期 _shiguangNativeBridge 还没准备好导致失效
     */
    function postRawMessage(msg) {
        if (window._shiguangNativeBridge && typeof window._shiguangNativeBridge.postMessage === 'function') {
            window._shiguangNativeBridge.postMessage(msg);
            return;
        }
        if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.shiguangBridge) {
            window.webkit.messageHandlers.shiguangBridge.postMessage(msg);
            return;
        }
        if (typeof window.cefQuery === 'function') {
            window.cefQuery({ request: msg });
            return;
        }
        console.warn("[ShiguangBridge] Native bridge unavailable:", msg);
    }

    /**
     * 通用底层管道：将请求统一转为 JSON 发送给 Native
     */
    function postMessageToNative(action, payload, callbackId) {
        var msg = JSON.stringify({
            action: action,
            callbackId: callbackId || null,
            payload: payload ? JSON.stringify(payload) : null
        });

        postRawMessage(msg);
    }

    /**
     * Native 异步逻辑完成后的响应全局入口
     */
    window._shiguangNativeCallback = function(callbackId, isSuccess, result) {
        var cb = callbacks[callbackId];
        if (cb) {
            if (isSuccess) {
                cb.resolve(result);
            } else {
                cb.reject(result);
            }
            delete callbacks[callbackId];
        }
    };

    // 1. 异步 Promise 调用的 JS 接口
    var shiguangBridgePromise = {
        showAlert: function(titleText, contentText, confirmText) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                postMessageToNative('showAlert', {
                    titleText: titleText || '',
                    contentText: contentText || '',
                    confirmText: confirmText || null
                }, id);
            });
        },
        showPrompt: function(titleText, tipText, defaultText, validatorJsFunction) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                postMessageToNative('showPrompt', {
                    titleText: titleText || '',
                    tipText: tipText || '',
                    defaultText: defaultText || '',
                    validatorJsFunction: validatorJsFunction || ''
                }, id);
            });
        },
        showSingleSelection: function(titleText, items, defaultSelectedIndex) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                var itemsJson = (typeof items === 'string') ? items : JSON.stringify(items || []);
                postMessageToNative('showSingleSelection', {
                    titleText: titleText || '',
                    itemsJsonString: itemsJson,
                    defaultSelectedIndex: defaultSelectedIndex !== undefined ? defaultSelectedIndex : -1
                }, id);
            });
        },
        saveImportedCourses: function(coursesJsonString) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                postMessageToNative('saveImportedCourses', { coursesJsonString: coursesJsonString }, id);
            });
        },
        saveCourseConfig: function(configJsonString) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                postMessageToNative('saveCourseConfig', { configJsonString: configJsonString }, id);
            });
        },
        savePresetTimeSlots: function(timeSlotsJsonString) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                postMessageToNative('savePresetTimeSlots', { timeSlotsJsonString: timeSlotsJsonString }, id);
            });
        },
        saveComboSchedule: function(comboScheduleJsonString) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                var comboJson = (typeof comboScheduleJsonString === 'string') ? comboScheduleJsonString : JSON.stringify(comboScheduleJsonString || {});
                postMessageToNative('saveComboSchedule', { comboScheduleJsonString: comboJson }, id);
            });
        },
        /**
         * 登记"自动同步目标"（GUET 专版扩展）。
         * payload: { semesterId, baseUrl, adapterId, adapterName }
         */
        saveSyncTarget: function(payload) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                var p = payload || {};
                postMessageToNative('saveSyncTarget', {
                    semesterId: p.semesterId != null ? String(p.semesterId) : null,
                    baseUrl: p.baseUrl != null ? String(p.baseUrl) : null,
                    adapterId: p.adapterId != null ? String(p.adapterId) : null,
                    adapterName: p.adapterName != null ? String(p.adapterName) : null
                }, id);
            });
        },
        /**
         * 保存学号/密码用于"会话过期自动重登"（GUET 专版扩展，**必须用户明确同意后**调用）。
         * 平台侧使用 Android Keystore 加密存储；clear=true 时清除已保存凭据。
         */
        saveGuetCredential: function(username, password, clear) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                postMessageToNative('saveGuetCredential', {
                    username: username != null ? String(username) : null,
                    password: password != null ? String(password) : null,
                    clear: !!clear
                }, id);
            });
        },
        /**
         * 设置当前导入目标课表（静默自动导入用）。
         */
        setImportTable: function(tableId) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                postMessageToNative('setImportTable', { tableId: tableId != null ? String(tableId) : null }, id);
            });
        },
        /**
         * 取当前适配器脚本源码（静默自动导入用，由原生侧从仓库文件读取）。
         */
        getAdapterScript: function() {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                postMessageToNative('getAdapterScript', {}, id);
            });
        },
        /**
         * 查询当前页面是否应触发静默自动导入；返回 { tableId } 或 null。
         * 配置由原生侧保存，因此跨域（门户 → 教务）同样有效。
         */
        getAutoImportConfig: function(currentUrl) {
            return new Promise(function(resolve, reject) {
                var id = 'cb_' + (++callbackCounter) + '_' + Date.now();
                callbacks[id] = { resolve: resolve, reject: reject };
                postMessageToNative('getAutoImportConfig', { url: currentUrl != null ? String(currentUrl) : null }, id);
            });
        }
    };

    // 2. 单向/同步调用的 JS 接口
    var shiguangBridge = {
        showToast: function(message) {
            postMessageToNative('showToast', { message: message });
        },
        notifyTaskCompletion: function() {
            postMessageToNative('notifyTaskCompletion');
        }
    };

    // 3. 挂载全局对象
    window.shiguangBridgePromise = shiguangBridgePromise;
    window.shiguangBridge = shiguangBridge;

    // 旧版兼容接口
    window.AndroidBridgePromise = shiguangBridgePromise;
    window.AndroidBridge = shiguangBridge;

    // 4. GUET 专版：静默自动导入
    //    配置保存在**原生侧**（localStorage 按源隔离，门户→教务跨域会失效）。
    //    每次页面加载后询问原生"本页是否该自动导入"；命中则回填课表 → 取脚本 → 执行。
    //    效果：统一身份认证登录完成、跳回教务页面的那一刻，导入自动发生，无需点"执行导入"。
    (function() {
        function run() {
            if (window.__shiguangAutoImportRunning) return;
            var query;
            try { query = shiguangBridgePromise.getAutoImportConfig(location.href); }
            catch (e) { return; }
            if (!query || typeof query.then !== 'function') return;

            query.then(function(cfg) {
                if (!cfg || window.__shiguangAutoImportRunning) return;
                window.__shiguangAutoImportRunning = true;
                window.__shiguangAutoImport = true;
                console.log('[ShiguangAutoImport] 触发自动导入，目标课表=' + cfg.tableId);
                return Promise.resolve()
                    .then(function() {
                        if (cfg.tableId) return shiguangBridgePromise.setImportTable(cfg.tableId);
                        return null;
                    })
                    .catch(function(e) { console.warn('[ShiguangAutoImport] setImportTable 失败', e); })
                    .then(function() { return shiguangBridgePromise.getAdapterScript(); })
                    .then(function(script) {
                        if (!script) { console.warn('[ShiguangAutoImport] 未取到适配脚本'); return; }
                        try { (new Function(script))(); }
                        catch (e) { console.warn('[ShiguangAutoImport] 脚本执行异常', e); }
                    })
                    .catch(function(e) { console.warn('[ShiguangAutoImport] 失败', e); });
            }).catch(function(e) { console.warn('[ShiguangAutoImport] 查询失败', e); });
        }

        // 等 SPA 初始化完成后再判断
        setTimeout(run, 1500);
    })();
})();
""".trimIndent()

/**
 * 包装适配脚本：IIFE 沙箱隔离与异常捕获
 */
fun wrapAdapterScript(rawJsCode: String): String {
    return """
        (function() {
            (function() {
                var bridge = window.shiguangBridgePromise;
                var orig = bridge && bridge.showPrompt;
                if (typeof orig !== "function") return;

                bridge.showPrompt = function(title, tip, def, validator) {
                    if (typeof validator === "string" && /^[A-Za-z_${'$'}][\w${'$'}]*$/.test(validator)) {
                        var fn = null;
                        try { fn = eval(validator); }
                        catch (e) { console.warn("[ShiguangBridge] validator '" + validator + "' not found", e); }

                        if (typeof fn === "function") {
                            window[validator] = fn;
                        } else {
                            try { window.shiguangBridge.showToast("校验器 '" + validator + "' 未找到或不是函数"); } catch (_) {}
                        }
                    }
                    return orig.call(bridge, title, tip, def, validator);
                };
            })();
            try {
                $rawJsCode
            } catch (e) {
                window.shiguangBridge.showToast("适配脚本执行出错: " + e.message);
                console.error("[ShiguangBridge] 适配脚本执行异常: ", e);
            }
        })();
    """.trimIndent()
}