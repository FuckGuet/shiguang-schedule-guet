# 拾光课程表 · GUET 畅课原生 P0/P1

以 apk-c/03-feature-map.md 的编号为索引，参照 06-network-api.md、endpoints.json 和 07-timetable-spec.md。路径存在不等于 GUET 支持；新增请求方法、响应字段均为 **inferred**。只参考文字与接口名，未移植第三方资源。以下为当前覆盖范围，不是原应用等价声明。

## 功能对照

|编号|功能|本版范围与边界|
|---|---|---|
|F01|组织与认证|固定 GUET，Android 9+ 隔离 WebView 登录，401/403、重定向或 HTML 登录页要求重新认证|
|F02|首页与课程|课程、近期优先、按名称/课程号/公告内容搜索；沿用最近开课首 50 条|
|F03|内容与大纲|原生六分区，完整大纲从课程网页查看|
|F04|课表|周次、星期、时间、地点列表及缓存结构；真实字段待确认，未推算校历|
|F05|签到|雷达列表、数字、二维码、自助、分组；仅网页手动操作，不发签到请求|
|F06|作业|待办全部/逾期/待提交，课程作业首 20 条及网页入口；待提交以待办未锁定且未逾期近似，不代表服务器提交记录|
|F07|考试|测验列表及解析，待确认；不作答、不交卷|
|F08|讨论|主题与纯文本摘要，待确认；不发帖|
|F09|问卷|未原生接入|
|F10|成绩|总分、构成、占比与得分；待确认，缺失不作零分|
|F11|公告通知|课程/学校公告与提醒、详情、本地已读；无远程回执|
|F12|直播会议|未集成音视频 SDK|
|F13|小组|仅签到中心分组入口，不管理分组|
|F14|互动课堂|未原生接入|
|F15|文件|保留受限网页选择器与下载，登录阶段禁用|
|F16|扫码|二维码签到入口，不申请相机权限、不解码|
|F17|定位|禁用 WebView 定位，不模拟定位|
|F18|信标|未接入蓝牙扫描|
|F19|推送|通知为刷新拉取，未接入推送 SDK|
|F20|个人资料|我的、退出、档案占位；真实档案待确认|
|F21|学习扩展|未集成 SCORM、AI 等扩展|
|F22|主题字号|系统/浅色/深色，标准/大号叠加系统字号；未新增语言包|
|F23|第三方账号|不绑定第三方服务|
|F24|离线|同会话课程/课表快照、已读 ID、外观 JSON；无离线登录和离线提交|

## 接口清单

原生客户端固定 https://courses.guet.edu.cn，HTTPS 主机检查，禁止自动重定向。原有 POST 为只读查询，未引入修改类请求。

|状态|方法及路径（省略查询参数）|用途|
|---|---|---|
|沿用|POST /api/my-courses|课程查询|
|沿用|GET /api/todos、/api/user/recently-visited-courses|待办与最近课程|
|沿用|GET /api/radar/rollcalls|雷达点名快照|
|沿用|GET /api/bulletins/latest、/api/org-bulletin/bulletins/latest、/api/alert/messages|通知聚合|
|沿用|GET /api/courses/{id}/homework-activities、/api/courses/{id}/bulletins、/api/courses/{id}/modules/rollcalls|课程详情|
|inferred，未启用|GET /api/profile|用户姓名和院系|
|inferred，未启用|GET /api/courses/{id}/timetables|周次、星期、时间、教室|
|inferred，未启用|GET /api/courses/{id}/exams|测验标题、截止时间|
|inferred，未启用|GET /api/courses/{id}/student/score-item-groups|总分、构成、权重|
|仅解析器|讨论主题列表路径待确认|不将 topic-categories 当作主题列表|

## 数据边界与验收

- Remote 不自动调用 inferred 接口。非演示界面相应内容置灰并显示“待后端确认”。用授权测试账号对照校方接口说明与脱敏响应，确认方法、权限、分页、时区、周次起点、权重单位和空值；先补脱敏离线样例，再按分区启用。不要将真实账号、Cookie 或成绩写入测试。
- SharedPreferences 以会话摘要隔离，课程主请求失败才尝试同会话快照；失效、登出清快照和已读，保留外观。演示仅 Debug 手动进入，不回填真实缓存、不打开真实业务页。课程离线详情不缓存。切账号、过期、断网和重新登录分别验证。
- 数字签到 4–6 位为临时本地格式检查，非校方规则。号码不保存、不带入 URL。网页定位为课程页或畅课首页，需用户找到签到并重新输入；不承诺网页支持定位、相机或信标。用测试账号检查关闭/返回、文件选择、下载与登录权限边界。
- TronTokens 负责颜色、尺寸和排版。检查两种系统主题、字号、屏幕旋转、系统栏、键盘和两个 Activity 截图；允许截图后注意账号与成绩隐私。
- 构建文件仅 Debug 显式引入 tooling。为避免 Release 主源码依赖预览注解，静态内容在 GuetCoursesScreens.kt，12 个 @Preview 包装入口在 GuetCoursesParserTest.kt。用 Debug 变体验证 IDE 是否发现测试源集预览；若需主源集预览或编译 Release 测试，先确认 preview 依赖及源集授权。
- 主代理验收：:shared:jvmTest、:androidApp:testDebugUnitTest、:androidApp:assembleRelease。另核对 Release 不出现演示入口，检查所有页面加载、空态、失败重试及已读持久化。
