<div align="center">

# 拾光课程表 · GUET 专版 (`shiguang-schedule-guet`)

![GitHub License](https://img.shields.io/github/license/FuckGuet/shiguang-schedule-guet)
![GitHub Repo stars](https://img.shields.io/github/stars/FuckGuet/shiguang-schedule-guet)

**桂林电子科技大学（GUET）定制版** —— 基于开源项目 [ShiGuangSchedule/shiguangschedule](https://github.com/ShiGuangSchedule/shiguangschedule)（Apache-2.0）派生开发。

</div>

---

## GUET 专版核心特性

在完整保留上游「拾光课程表」多端课表管理与原生教务导入能力的基础上，专版围绕桂林电子科技大学校园场景补充了以下功能：

- **原生教务登录与课表导入**：支持本科统一认证（CAS）/ 独立认证（LDAP）与校园作息模板适配，导入流程与上游主线完全兼容。
- **后台自动同步与风控保护**：基于 `WorkManager` 周期同步课表；遇到密码失效时自动暂停后台重登（熔断保护），避免频繁尝试触发账号锁定。
- **教务只读查询**：支持成绩单、培养方案、考试安排、等级考试只读查询（严格同源校验 + 学号一致性校验，不提交任何修改或评教操作）。
- **校园生活工具**：
  - **宿舍电费查询**：独立进程 WebView 完成学校页面验证后，通过原生 HTTP GET 读取电表记录，不携带任何教务 Cookie。
  - **空教室查询**：使用教务同源会话打开只读空教室页面。
  - **花江校区离线地图 & 楼栋导航**：内置花江校区离线示意图（支持缩放/拖动与建筑名检索）及外部地图手工坐标交接。
  - **多进程门户隔离**：本科 CAS/LDAP、教务二、研究生 CAS/直连、电费查询均运行在独立进程与独立 WebView 数据目录中，互不串 Cookie。

---

## 隐私、安全与合规声明

- **无第三方服务器**：所有教务、电费、查询请求均由设备端直连学校官方域名，不经过任何第三方中转服务器。
- **本地加密凭据**：仅在用户明确同意后，使用 Android Keystore（AES-256-GCM）加密存储教务凭据，且已通过 `backup_rules.xml` 与 `data_extraction_rules.xml` 排除云备份与设备迁移。
- **明文流量白名单**：`network_security_config.xml` 默认禁止全局明文 HTTP，仅对校内暂未全站 HTTPS 的白名单域名（`sdcx.guet.edu.cn`、`yjsjy.guet.edu.cn`）放行。
- **免责声明**：本项目仅供桂林电子科技大学师生个人学习、研究与日常课表管理使用，与桂林电子科技大学官方无隶属关系。请遵守学校网络与教务系统使用规范。

---

## 本地编译指南

### 环境要求

| 组件 | 版本要求 |
|---|---|
| JDK | 21 |
| Android Gradle Plugin | 9.3.1 |
| Kotlin / Compose Multiplatform | 2.4.0 / 1.11.1 |
| Android SDK Platform | `platforms;android-37.0` |
| Android SDK Build-Tools | `build-tools;37.0.0`、`build-tools;36.0.0` |

### 编译命令（Windows PowerShell）

1. 在项目根目录创建 `local.properties`（已被 `.gitignore` 忽略，切勿提交）：
   ```properties
   sdk.dir=D\:\\Env\\Android\\Sdk
   ```
2. 运行单元测试与编译 Release APK：
   ```powershell
   $env:JAVA_HOME = "D:\Env\Java\jdk-21.0.12.1"
   .\gradlew.bat :shared:jvmTest :androidApp:testDebugUnitTest --console=plain
   .\gradlew.bat :androidApp:assembleRelease --console=plain
   ```
   产物输出路径：`androidApp/build/outputs/apk/release/`（默认使用 debug 签名用于测试；正式分发请自行配置 release keystore，切勿将密钥文件提交至仓库）。

---

## 上游原版功能介绍（拾光课程表）

> [!WARNING]
> 从 **2.x** 版本开始，上游项目已迁移到 Compose Multiplatform 多平台框架。
> - Android：支持 Android 8.0+（本专版多进程隔离特性建议 Android 9.0+）。
> - Desktop (JVM) / iOS：上游提供实验性支持，本专版主要聚焦 Android 端。

### 主页面与个性化
- **今日课表 / 周课表 / 我的**：支持左右滑动切换周次、快速跳转周次、长按调整课程块。
- **深色适配**：应用主体与桌面小组件均支持深色模式。
- **多种桌面小组件**：支持超小（2x1）、紧凑、双日、垂直列表等样式。
- **课表配置与导入导出**：支持多课表独立时间表、JSON 备份导入导出、ICS 日历导出、系统日历同步、WebDAV 云备份、节假日免打扰提醒。

---

## 致谢与上游链接

- 上游主仓库：[XingHeYuZhuan/shiguangschedule](https://github.com/XingHeYuZhuan/shiguangschedule)（Apache License 2.0）
- 上游适配脚本仓库：[XingHeYuZhuan/shiguang_warehouse](https://github.com/XingHeYuZhuan/shiguang_warehouse)
- 开源协议：[Apache License 2.0](LICENSE)
