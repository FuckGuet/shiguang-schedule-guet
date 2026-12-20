package com.xingheyuzhuan.shiguangschedule.data.guet

/** guet.33: campus APK labels are not equivalent to legacy timetable APK role names. */
enum class GuetAuthenticationMode(
    val title: String,
    val evidence: String,
    val status: String,
    /** Native authentication + timetable import, NOT merely opening an official login page. */
    val supported: Boolean,
    val portal: GuetServicePortal
) {
    UNDERGRADUATE_UNIFIED(
        "本科统一认证",
        "Campus APK pcportal/CAS branch; separate from undergraduate_ldap.",
        "学校统一登录页；未实现原生统一认证与课表导入",
        false, GuetServicePortal.UNDERGRADUATE_CAS
    ),
    UNDERGRADUATE_INDEPENDENT(
        "本科独立认证",
        "Campus APK undergraduate_ldap: student/ldap/login; implemented by GuetAutoLogin.",
        "现有 LDAP 原生登录与导入；也可进入独立学校页面",
        true, GuetServicePortal.UNDERGRADUATE_LDAP
    ),
    TOP_UPGRADE(
        "专升本（旧版教务）",
        "Campus APK upgraded-undergraduate text and bkjwsrv branch; not inferred from student ID.",
        "旧版教务入口；原生协议及课表转换未实现",
        false, GuetServicePortal.LEGACY_ACADEMIC
    ),
    POSTGRADUATE_UNIFIED(
        "研究生统一认证",
        "Campus APK postgraduate_cas: CAS -> yjsjy/oauthLogin/gldzkj.",
        "研究生学校统一登录页；不复用本科凭据或导入解析",
        false, GuetServicePortal.POSTGRADUATE_CAS
    ),
    POSTGRADUATE_INDEPENDENT(
        "研究生独立认证",
        "Campus APK independent: yjsjy/home/stulogin; not automatically labelled SouthSoft.",
        "研究生独立登录页；原生认证与课表转换未实现",
        false, GuetServicePortal.POSTGRADUATE_DIRECT
    )
}
