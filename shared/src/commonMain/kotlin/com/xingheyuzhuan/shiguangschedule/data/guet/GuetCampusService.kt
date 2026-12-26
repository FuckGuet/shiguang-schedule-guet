package com.xingheyuzhuan.shiguangschedule.data.guet

/**
 * GUET 专版「校园服务」目录：仅保留纯校园生活工具（去重教务查询与底部已有课表/导入导出入口，
 * 移除内置畅课与未核验空壳）。
 */
enum class GuetCampusAction {
    CAMPUS_RUN,
    SMART_CLASS,
    ELECTRICITY,
    CLASSROOM,
    LIBRARY,
    CAMPUS_MAP,
    BUILDING_NAVIGATION,
    COMMON_WEBSITES
}

data class GuetCampusService(
    val title: String,
    val status: String,
    val detail: String,
    val action: GuetCampusAction
)

object GuetCampusServices {
    val entries = listOf(
        GuetCampusService("智慧体育", "原生只读查询", "AI 阳光跑、点位、体测成绩与人脸采集状态。", GuetCampusAction.CAMPUS_RUN),
        GuetCampusService("智慧课堂", "直播回放 / 字幕 / PPT", "复用统一认证直看我的课程、多机位直播回放、AI 语音全文与课件 PPT。", GuetCampusAction.SMART_CLASS),
        GuetCampusService(
            title = "电费查询",
            status = "只读查询 / 充值页",
            detail = "仅需完整房间编码；独立进程验证后通过原生 GET 查询学校电费接口（最多 10 条记录），不发送教务凭据或 Cookie。充值跳转学校官方支付页。",
            action = GuetCampusAction.ELECTRICITY
        ),
        GuetCampusService(
            title = "空教室",
            status = "原生接口只读查询",
            detail = "直接调用本科教务同源只读接口查询空闲教室，支持校区、教学楼、日期与节次筛选。",
            action = GuetCampusAction.CLASSROOM
        ),
        GuetCampusService(
            title = "图书馆检索",
            status = "OPAC 公开书目",
            detail = "直接查询桂电图书馆 OPAC 公开馆藏书目，不携带任何教务会话或 Cookie。",
            action = GuetCampusAction.LIBRARY
        ),
        GuetCampusService(
            title = "校园地图",
            status = "离线示意图 · 2023-07-01",
            detail = "内置花江校区离线示意图（数据截至 2023-07-01），支持缩放与拖动；不是实时地图，不提供定位或路线导航。",
            action = GuetCampusAction.CAMPUS_MAP
        ),
        GuetCampusService(
            title = "楼栋导航",
            status = "建筑检索与外部地图",
            detail = "按楼栋名检索并交接外部地图应用打开或手工输入坐标。",
            action = GuetCampusAction.BUILDING_NAVIGATION
        ),
        GuetCampusService(
            title = "常用网站",
            status = "官方 HTTPS 直达",
            detail = "按教务教学、校园生活、官方信息分类通过系统浏览器打开学校官方站点，不发送教务凭据或 Cookie。",
            action = GuetCampusAction.COMMON_WEBSITES
        )
    )
}
