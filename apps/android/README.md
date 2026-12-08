# Android 客户端

**当前实现为 Kotlin + Jetpack Compose。** 工程位于 `apps/android/`，界面、导航、系统交互和平台状态都在 Kotlin；协议、会话、草稿和业务规则仍由共享 Go 核心提供，经 `core/portable` 生成 gomobile AAR 复用。旧的 Gio 生产模块、Go 探针、`go.mod` 和评估打包入口已退役，历史源码可用 `git show 9f78fbf:apps/android/app` 查。

## 工程结构

| 路径 | 内容 |
| --- | --- |
| `app/src/main/java/cn/byr/bbs/byrclient/agent/` | 模块化 AI Agent 界面（对话、历史侧边栏、记忆与偏好、模型设置、Markdown、左滑引用） |
| `app/src/main/java/cn/byr/bbs/byrclient/` | Compose 界面、ViewModel、阅读缓存、平台凭据与媒体 |
| `core/portable/`（仓库根） | 可绑定的 Go 门面：用例分派、请求取消、会话代数、资源暂存 |
| `tools/cmd/android-aar` | 生成 `libgojni.so` 与 Java 存根的 AAR，校验 ABIs 和 16 KB 段对齐 |
| `tools/android/fixture.py` | 回环论坛夹具，供 UI → Kotlin → Go → HTTP 全链路测试 |
| `tools/android/run_e2e.py` | 独立运行每条 instrumentation 用例、留证并汇总 JUnit |

- 包名 `cn.byr.bbs.byrclient`；E2E 变体使用 `cn.byr.bbs.byrclient.e2e`，清数据、安装和写入只针对该包。
- `forum` 变体只打包 `arm64-v8a` 原生库；`e2e` 变体保留 AAR 的 `arm64-v8a` 与 `x86_64`，用于真机和模拟器。
- Compose Material 3、AndroidX Navigation、页面级 `ViewModel`；会话随 `sessionEpoch` 重建导航和缓存。
- 凭据由 Android Keystore 加密后写入 `noBackupFilesDir`，Go 只持有文档读写接口；旧版 `session.json` 会迁移并在校验可读后删除。

## 功能

- 登录、网页登录诊断、会话恢复、保存账号、切换/移除账号和退出；切号清空阅读缓存，旧回包按代际丢弃。
- 搜索：首页默认提供模块化 AI 问答（支持 Kimi / GLM / DeepSeek API Key 加密配置、实时分区/版面流量查询、热门/搜帖/读帖/查用户/收藏帖/阅读历史只读工具调用、账号隔离的长期记忆与跨对话历史记忆及回答偏好设置、站外联网搜索与外部浏览器打开、顶部模式栏随对话滚动、输入框旁 DeepSeek 式模型/联网切换、轻度右滑呼出仿 ChatGPT 历史侧边栏、搜索页默认隐藏底部导航栏并支持拖住输入框上滑呼出）；同时保留全站标题、作者和指定版面搜索，分页、部分板块失败提示和同参重试。
- 浏览：分区树、版面、置顶折叠、主题/楼层分页、时间线、今日十大、版面推荐、收藏版面和文章收藏、阅读历史；分区（含时间线）与版面均支持顶栏刷新、下拉刷新与底部上拉动画反馈。
- 阅读：图文正文、UBB 样式、站内表情、头像、可点击跳转原楼层的楼层引用、楼主主页跳转、匿名作者、复制正文/链接、点赞/点踩；收藏与刷新并列在右上角顶栏，版面与更多收纳在标题附近；底部默认回复主题、点击楼层回复按钮切换回复楼层并直接呼出键盘与表情面板（保留完整编辑器入口）；楼层主体左滑呼出主题色 AI 机器人按钮进入引用问答（保留最右侧 36dp 边缘返回手势）；超时或坏数据保留当前正文并提供同参重试；返回版面保持原列表位置。
- 创作：新帖、主题回复、楼层回复、编辑、删除、草稿自动保存与恢复、账号隔离、匿名/签名/邮件提醒/转出、附件选择/上传/删除；服务器成功但本地清理失败时只提交一次并明确提示。
- 互动：单选投票和竞猜读取/提交，结果与权限状态；多选投票协议字段仍待确认。
- 消息：联系人会话、收发箱、写信、回复、转发、删除、回复/@ 提醒及已读；消息列表与私信气泡内头像均可直接跳转个人主页，私信顶栏整合资料、带标题写信与刷新并支持下拉刷新。
- 个人中心：资料、他人主页头像栏左滑调用 AI 引用该用户信息、顺序逐版按需查找且凑满 4 篇即停（带缓存更新与上拉动画）的历史发帖、直接进入聊天式私信、黑名单、阅读历史清空、主题/配色/字号/IPv6 设置、AI 模型与记忆偏好入口、缓存清理、退出登录、论坛发布信息与字体许可证。
- 系统：edge-to-edge 系统栏、IME insets、手势/三键返回、纯横向平移无淡入淡出的页面切换动画、横屏双栏阅读（版面列表 + 正文）、Activity 重建恢复、系统文件选择器保存图片、GIF/图片缩放。

## 构建与验证

需要 Android SDK、NDK `28.2.13676358`、JDK 17+ 和 Go；Gradle Wrapper 锁定 8.14.3 与官方 SHA-256。

```sh
go run ./tools/dev check                         # core/tools/desktop + Android JVM 测试与 lint
go run ./tools/dev check --scope android         # 只跑 Android 检查
go run ./tools/dev build android                 # ARM64 预览包
go run ./tools/dev e2e android --serial <serial> # 每条用例独立跑，需已连接设备
```

- 预览包输出 `dist/android/`：`BYR-Client-android-arm64.apk`、`FONT-LICENSE.txt`、`manifest.json`。当前为 debug 签名预览，`manifest.json` 记录 SHA-256、版本、目标 SDK 和 ABI。
- E2E 输出 `build/e2e/<时间戳>/`：每条用例的 `am instrument` 日志、失败截图、过滤后的 Logcat、夹具状态、`junit.xml` 和 APK 指纹清单。
- 夹具端口默认 17462，通过 `adb reverse` 暴露给测试包；Go 桥只允许回环地址的测试出口，生产变体使用真实源站。测试账号 `fixture` / `fixture-password`，`fixture-two` 用于多账号。
- 测试包安装使用 `adb -s <serial> install -r -t`；所有 adb 调用都锁定显式序列号。实体手机需被 `adb devices` 识别后才会执行同一套用例。Runner 对会写 `/sdcard/Download` 或修改 `wm size`/`density`/旋转的 3 条用例做模拟器专用限制，实体设备在 JUnit 标 `skipped`；附件按需推送并校验/清理；失败截图仅模拟器，Logcat 只取项目 Tag 的有限尾部；`--port` 只改宿主端口，设备端固定 `tcp:17462`，结束只清理本次创建的 reverse。

真机、线上账号写入、正式签名和生产站点验证不属于本地默认流程；未执行的项目按「未运行」记录，不写成通过。
