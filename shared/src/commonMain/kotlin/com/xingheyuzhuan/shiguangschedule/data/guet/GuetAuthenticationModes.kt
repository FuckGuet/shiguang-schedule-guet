package com.xingheyuzhuan.shiguangschedule.data.guet

/** 本科教务认证入口范围（仅保留本科统一认证与本科独立 LDAP 认证）。 */
enum class GuetAuthenticationMode(
    val title: String,
    val evidence: String,
    val status: String,
    /** Native authentication + timetable import, NOT merely opening an official login page. */
    val supported: Boolean,
    val portal: GuetServicePortal
) {
    UNDERGRADUATE_INDEPENDENT(
        "本科独立认证",
        "undergraduate_ldap: student/ldap/login; implemented by GuetAutoLogin (RSA PKCS#1 v1.5).",
        "已支持原生登录、课表导入与只读教务查询；也可打开独立学校页面",
        true,
        GuetServicePortal.UNDERGRADUATE_LDAP
    ),
    UNDERGRADUATE_UNIFIED(
        "本科统一认证",
        "pcportal/CAS branch; separate from undergraduate_ldap.",
        "学校统一登录页；未实现原生统一认证与课表导入",
        false,
        GuetServicePortal.UNDERGRADUATE_CAS
    )
}
