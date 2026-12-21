package com.xingheyuzhuan.shiguangschedule.data.guet

/**
 * Campus integration boundary (guet.31): only the 15 campus-service items from
 * GUET campus APK 2.2.0 are inventoried. Candidate strings are NOT working APIs.
 * Existing import, authentication and calendar implementations remain authoritative.
 */
enum class GuetCampusAction { GRADES, CALENDAR, TRAINING_PLAN, EXAMS, LEVEL_SCORES, CLASSROOM, TIMETABLE, CAMPUS_MAP, ELECTRICITY, COURSES, BUILDING_NAVIGATION, COMMON_WEBSITES, PENDING }

data class GuetCampusService(
    val title: String,
    val group: String,
    val status: String,
    val detail: String,
    val action: GuetCampusAction = GuetCampusAction.PENDING
)

object GuetCampusServices {
    val entries = listOf(
        GuetCampusService("成绩单", "教务查询", "原生只读查询", "使用已保存的本科教务账号查询本人成绩；验证码或会话失效时需重新登录。", GuetCampusAction.GRADES),
        GuetCampusService("培养方案", "教务查询", "原生只读查询", "使用已保存的本科教务账号查看培养方案，不触发毕业信息生成。", GuetCampusAction.TRAINING_PLAN),
        GuetCampusService("考试安排", "教务查询", "原生只读查询", "使用已保存的本科教务账号查询公布的考试安排。", GuetCampusAction.EXAMS),
        GuetCampusService("等级考试", "教务查询", "成绩查询 · 非报名", "当前仅有等级成绩查询；校园圈报名入口与成绩不是同一功能。", GuetCampusAction.LEVEL_SCORES),
        GuetCampusService("教学评价", "教务查询", "待核验 · 涉及提交", "已发现问卷与提交接口字符串；认证、问卷规则和提交流程尚未证实。不自动评教。"),
        GuetCampusService("教材评价", "教务查询", "待核验 · 涉及提交", "已发现教材评价检索入口；不猜测提交参数，不自动提交评价。"),
        GuetCampusService("实验选课", "教务查询", "待核验 · 涉及选退课", "已发现实验系统跳转和选课列表线索；需独立确认令牌及选退课边界。"),
        GuetCampusService("导出日历", "课表工具", "使用拾光原有功能", "进入原有导入导出页，手动选择 ICS 导出；不使用 GUETHUB 订阅。", GuetCampusAction.CALENDAR),
        GuetCampusService("课程表", "课表工具", "使用拾光原有课表", "直接返回本地课表，不新增导入链。", GuetCampusAction.TIMETABLE),
        GuetCampusService("畅课", "课表工具", "独立隔离 · 原生待办/课程/点名", "使用独立隔离进程登录学校畅课，原生查看待办作业 DDL、课程作业公告与点名雷达，支持课件下载与作业附件上传；与本科教务 Cookie 物理隔离，不自动签到。", GuetCampusAction.COURSES),
        // guet.30: AOT-validated read-only GET paths are open; free-list payload/result semantics remain unverified.
        GuetCampusService("空教室", "校园生活", "教务页面 · 会话与筛选待核验", "打开本科教务同域页面并复用主进程 Cookie；学校是否接受 LDAP 会话尚未实测。如需额外 CAS 登录仍由学校页面处理；筛选参数与结果尚未验证。", GuetCampusAction.CLASSROOM),
        GuetCampusService("楼栋导航", "校园生活", "待恢复实时建筑坐标", "原校园圈可从建筑目录取得 GPS 坐标并交给地图。当前版本仅有离线示意索引和手工坐标入口，缺少实时建筑数据接入；离线图面位置不是 GPS。", GuetCampusAction.BUILDING_NAVIGATION),
        // guet.32: APK image only; user's integration authorization statement is recorded in release notes.
        GuetCampusService("校园地图", "校园生活", "离线花江校区图 · 2023-07-01", "展示校园圈 APK 内置示意图，支持缩放和拖动。数据截至2023年7月1日；不是实时地图，不提供定位或路线导航。", GuetCampusAction.CAMPUS_MAP),
        GuetCampusService("常用网站", "校园生活", "官方站点分类 · 浏览器直达", "按教务教学、校园生活、官方信息分类打开学校官方站点，不发送教务凭据或 Cookie。", GuetCampusAction.COMMON_WEBSITES),
        GuetCampusService("电费查询", "校园生活", "学校接口只读查询 / 学校充值页", "仅需完整房间编码；原生 GET 查询学校 HTTP 电费接口，固定读取最多 10 条原始 XML 记录，不发送教务凭据或 Cookie；当前网络若返回验证网页会提示而不伪造数据。充值由用户进入学校支付页核对并付款；不后台下单。", GuetCampusAction.ELECTRICITY)
    )
}
