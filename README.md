<div align="center">

# 拾光课程表 · GUET 专版 (`shiguang-schedule-guet`)

![GitHub License](https://img.shields.io/github/license/FuckGuet/shiguang-schedule-guet)
![GitHub Repo stars](https://img.shields.io/github/stars/FuckGuet/shiguang-schedule-guet)

**桂林电子科技大学（GUET）定制版** —— 基于开源项目 [ShiGuangSchedule/shiguangschedule](https://github.com/ShiGuangSchedule/shiguangschedule)（Apache-2.0，`v2.2.0`）派生开发。

</div>

---

## GUET 专版核心特性

在完整保留上游「拾光课程表」多端课表管理与原生教务导入能力的基础上，专版围绕桂林电子科技大学本科生日常校园场景补充了以下功能：

- **原生教务登录与课表导入**：支持本科统一认证（CAS）/ 独立认证（LDAP）与校园作息模板适配，默认显示周末并启用一屏自适应高度。
- **后台自动同步与风控保护**：基于 `WorkManager` 周期同步课表；遇密码失效自动暂停后台重登（熔断保护），遇动态触发验证码自动保留会话 Cookie 并尝试 OCR 重试。
- **本科教务只读查询**：支持成绩查询、考试安排、已选课程、培养方案、全校开课查询与个人学籍信息只读查询（严格同源校验 + 学号一致性校验，不提交任何修改或评教操作）。
- **校园生活工具**：
  - **宿舍电费查询**：独立进程 WebView 完成学校页面验证后，通过原生 HTTP GET 读取电表记录，不携带任何教务 Cookie。
  - **空教室查询**：基于本科教务同源只读接口原生查询空闲教室，支持校区、教学楼、教室类型、日期与节次（自动兼容中午时段偏移映射）筛选及结果关键字过滤。
  - **图书馆检索**：直连学校 OPAC 公开检索馆藏书目。
  - **花江校区离线地图 & 楼栋导航**：内置花江校区离线示意图（支持缩放/拖动与建筑名检索）及外部地图手工坐标交接。
  - **常用网站**：分类汇总学校官方 HTTPS 站点，通过系统浏览器直达。
  - **多进程门户隔离**：本科 CAS/LDAP 与电费查询运行在独立进程与独立 WebView 数据目录中，互不串 Cookie。

---

## 隐私、安全与合规声明

- **无第三方服务器**：所有教务、电费、查询请求均由设备端直连学校官方域名，不经过任何第三方中转服务器。
- **本地加密凭据**：仅在用户明确同意后，使用 Android Keystore（AES-256-GCM）加密存储教务凭据，且已通过 `backup_rules.xml` 与 `data_extraction_rules.xml` 排除云备份与设备迁移。
- **明文流量白名单**：`network_security_config.xml` 默认禁止全局明文 HTTP，仅对校内暂未全站 HTTPS 的白名单域名（`sdcx.guet.edu.cn`）放行。
- **免责声明**：本项目仅供桂林电子科技大学师生个人学习、研究与日常课表管理使用，与桂林电子科技大学官方无隶属关系。请遵守学校网络与教务系统使用规范。

---

## 本地编译指南

### 环境要求

| 组件 | 版本要求 |
|---|---|
| JDK | 25 |
| Gradle | 9.9.3 (Wrapper) |
| Android Gradle Plugin | 9.5.3 |
| Kotlin / Compose Multiplatform | 2.4.21 / 1.12.2 |
| Android SDK Platform | `platforms;android-37.0` |
| Android SDK Build-Tools | `build-tools;37.0.0` |

### 编译命令（Windows PowerShell）

1. 在项目根目录创建 `local.properties`（已被 `.gitignore` 忽略，切勿提交）：
   ```properties
   sdk.dir=C\:\\Users\\<用户名>\\AppData\\Local\\Android\\Sdk
   ```
2. 运行单元测试与编译 APK：
   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-25"
   .\gradlew.bat :shared:jvmTest :androidApp:testDebugUnitTest --console=plain
   .\gradlew.bat :androidApp:assembleDebug :androidApp:assembleRelease --console=plain
   ```
   产物输出路径：`androidApp/build/outputs/apk/`（默认使用 debug 签名用于测试；正式分发请自行配置 release keystore，切勿将密钥文件提交至仓库）。

---

## 版本迭代详情（Changelog）

### `v2.2.0-guet.44`（`versionCode 79`）

相比 `v2.1.0-guet.43` 与上游 `v2.2.0`，本版本完成了上游大版本同步、本科教务查询链路重构与多项界面精简优化：

- **同步上游 `ShiGuangSchedule v2.2.0`**：
  - 升级构建工具链至 JDK 25、Gradle 9.9.3、AGP 9.5.3、Kotlin 2.4.21 与 Compose Multiplatform 1.12.2；
  - 跟进上游 Navigation 3、Material 3 Expressive 悬浮胶囊导航栏、CalDAV 日历同步与多端架构调整；
  - 专版默认开启「显示周末」并保留一屏自适应课表体验。
- **空教室查询全面改为原生只读 API**：
  - 移除旧版 WebView 方案，改为直连本科教务同源只读接口（`/student/for-std/room-free`、`/student/ws/room/get-buildings`、`/student/ws/room-borrow/get-unit-campus`、`/student/ws/room-borrow/free-list`）；
  - 解析页面内嵌 `_campusList`、`_roomTypeList` 与 `_units`，自动处理花江校区中午时段导致的节次 `value` 偏移；
  - 修复 `dateTimeSegmentCmd` 日期与参数格式导致的 `HTTP 500` 问题，并支持嵌套校区字段解析与名称排序；
  - 单校区场景下紧凑展示校区徽章，补充底部悬浮导航栏安全留白、系统返回键拦截及关键字过滤匹配统计。
- **本科教务查询与自动登录升级**：
  - 支持动态 `needCaptcha` 验证码判断与会话保留重试；
  - 升级三级 `studentId` 解析，新增「全校开课查询」与「个人学籍信息」只读查询，移除已失效的等级成绩/补考入口；
  - 在 `GuetAcademicErrors` 中透出安全的 HTTP 状态码与参数校验提示，其余未知异常维持脱敏兜底。
- **桂电校园中心与「更多」页面重构**：
  - 将功能中心整理为「校园服务 / 教务查询 / 账号与设置」三个零重复 Tab；
  - 移除内置畅课模块、本地 GPA 计算以及专升本 / 研究生认证入口，清理历史冗余描述与废弃文件；
  - 更新检查仓库切换至 `FuckGuet/shiguang-schedule-guet`（移除上游 Gitee 渠道），定制「更多」页面应用信息；
  - 补充楼栋导航等子页面的底部安全留白，消除 `GuetElectricityParser` 编译告警。

---

## 致谢与上游链接

- 上游主仓库：[ShiGuangSchedule/shiguangschedule](https://github.com/ShiGuangSchedule/shiguangschedule)（Apache License 2.0）
- 上游适配脚本仓库：[ShiGuangSchedule/shiguang_warehouse](https://github.com/ShiGuangSchedule/shiguang_warehouse)
- 开源协议：[Apache License 2.0](LICENSE)
