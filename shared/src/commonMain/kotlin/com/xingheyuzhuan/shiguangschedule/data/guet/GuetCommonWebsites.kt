package com.xingheyuzhuan.shiguangschedule.data.guet

data class GuetWebsite(
    val title: String,
    val group: String,
    val url: String,
    val description: String
)

/**
 * 常用校内官方站点目录：仅收录已核验的桂电官方 HTTPS 域名，
 * 跳转系统浏览器访问，不携带任何教务会话或 Cookie。
 */
object GuetCommonWebsites {
    val entries: List<GuetWebsite> = listOf(
        GuetWebsite("本科教务（新）", "教务与教学", "https://bkjwtest.guet.edu.cn", "超星智慧教务学生端"),
        GuetWebsite("本科教务（主）", "教务与教学", "https://bkjw.guet.edu.cn", "本科教学信息平台主站"),
        GuetWebsite("官方教学日历", "教务与教学", "https://www.guet.edu.cn/utsc/5722/list.htm", "教务处公开校历页面"),
        GuetWebsite("研究生管理系统", "教务与教学", "https://yjsjy.guet.edu.cn", "研究生教育管理系统"),
        GuetWebsite("畅课平台", "教务与教学", "https://courses.guet.edu.cn/", "在线教学与课程互动平台"),

        GuetWebsite("智慧校园融合门户", "校园生活", "https://pcportal.guet.edu.cn", "一网通办与校园服务门户"),
        GuetWebsite("一站式服务大厅", "校园生活", "https://fwdt.guet.edu.cn/EIP/caslogin.jsp", "校内业务办理大厅"),
        GuetWebsite("校园统一支付", "校园生活", "https://pay.guet.edu.cn", "电费与校内统一缴费平台"),
        GuetWebsite("财务缴费平台", "校园生活", "https://cwcx.guet.edu.cn/unifee/AlterPay/Login", "学杂费查询与缴费入口"),
        GuetWebsite("图书馆检索", "校园生活", "https://opac.guet.edu.cn", "馆藏书目公开检索"),

        GuetWebsite("桂林电子科技大学官网", "官方信息", "https://www.guet.edu.cn/", "学校官方网站首页"),
        GuetWebsite("教务处主页", "官方信息", "https://www.guet.edu.cn/jxzyzx", "教务通知与教学资源中心"),
        GuetWebsite("校外 WebVPN", "官方信息", "https://v.guet.edu.cn", "校外访问校内资源入口")
    )

    val allowedHosts: Set<String> = setOf(
        "bkjwtest.guet.edu.cn",
        "bkjw.guet.edu.cn",
        "www.guet.edu.cn",
        "yjsjy.guet.edu.cn",
        "courses.guet.edu.cn",
        "pcportal.guet.edu.cn",
        "fwdt.guet.edu.cn",
        "pay.guet.edu.cn",
        "cwcx.guet.edu.cn",
        "opac.guet.edu.cn",
        "v.guet.edu.cn"
    )
}
