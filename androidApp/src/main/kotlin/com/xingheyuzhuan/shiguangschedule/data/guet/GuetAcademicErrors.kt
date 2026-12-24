package com.xingheyuzhuan.shiguangschedule.data.guet

/** 不把解析器携带的 JSON、HTML、URL 或服务端正文暴露到日志/UI。 */
internal object GuetAcademicErrors {
    fun message(error: Exception): String = when (error) {
        is java.net.SocketTimeoutException -> "连接教务超时，请稍后重试"
        is java.io.IOException -> "连接教务失败，请检查网络后重试"
        is kotlinx.serialization.SerializationException -> "教务数据格式不兼容，已停止解析"
        else -> when (error.message) {
            "所选学期不在当前教务页面列表中，请重新获取学期" -> "所选学期已失效，请重新获取学期列表"
            "无法唯一确定当前学期，暂不使用学期列表第一项" -> "页面未提供可确认的学期，请使用页面导入并反馈日志"
            "课表页未提供 dataId；不使用闭源 APK 写死的编号" -> "课表页未提供查询所需的 dataId，已停止请求"
            "课表页未提供 bizTypeId，无法确认已选课程查询参数" -> "课表页未提供查询所需的 bizTypeId，已停止请求"
            "学生信息页中没有匹配当前学号的 studentId" -> "学生信息未匹配当前账号，已停止请求"
            "会话已过期，请重新登录" -> "会话已过期，请重新登录"
            "未获取到实验系统令牌，请确认账号已开通实验教学系统" -> "未获取到实验系统令牌，请确认账号已开通实验教学系统"
            "日期格式无效" -> "日期格式无效"
            "请先选择校区" -> "请先选择校区"
            "请至少选择一个节次" -> "请至少选择一个节次"
            else -> {
                val msg = error.message
                if (msg != null && SAFE_HTTP_STATUS.matches(msg)) msg
                else "教务响应结构不兼容或请求未通过安全校验，请反馈脱敏日志"
            }
        }
    }

    private val SAFE_HTTP_STATUS = Regex("^((空教室接口返回|教务返回) HTTP \\d{3}|获取教学楼失败（HTTP \\d{3}）)$")
}
