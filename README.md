# BYR Client

北邮人论坛客户端：**共享 Go 业务核心 + MyGo PC + 独立 Android UI**。

原 Flutter 客户端的业务能力已迁入 Go，并接入 MyGo 桌面界面。沿用原有功能流程作为迁移基线，后续页面设计与交互调整由项目所有者决定。

| 部分 | 当前状态 |
| --- | --- |
| PC | MyGo v0.9.1；登录、论坛阅读、发帖编辑、附件、收藏、时间线、消息、个人设置与全站标题搜索；AI 搜索暂未配置 |
| 共享核心 | 纯 Go 标准库；完整迁移的论坛接口、搜索用例、会话、发帖规则、草稿、历史、私信聚合、UBB 与共享资源 |
| Android | Kotlin + Jetpack Compose（`apps/android/`，Gradle Wrapper）；登录、分区/版面/主题阅读、时间线、收藏、发帖回复/编辑/删除、附件、搜索、消息、个人设置；ARM64 debug 预览，真机验收待执行 |
| 验证范围 | 本地合约与交互、Windows 原生菜单点击、真实只读接口、各模块 test/vet、Android 模拟器 E2E；线上写入与 Android 实机尚待验收 |

## 目录

```text
core/
  forum/                      # HTTP 协议、JSON 模型、认证、附件与实验加密接口
  application/                # 会话、发布、评价与私信业务用例
  local/                      # 按账号隔离的草稿、历史、偏好与序列化
  content/                    # UBB 正文解析、图片/文件标记、Unicode 编辑操作
  resources/                  # 201 个原有 GIF；fonts/ 共享中文字体与许可证
  portable/                   # gomobile AAR 门面，供 Android 复用共享核心
apps/
  desktop/
    internal/bootstrap/       # 显式组装核心与平台适配器
    internal/desktop/         # MyGo 页面、导航、异步任务和 UI 状态
    internal/platform/        # 系统凭据库、文件、对话框、剪贴板与浏览器
  android/
    app/                      # Kotlin/Compose Android 客户端（Gradle）
    gradle/                   # Gradle Wrapper 与版本目录
tools/                        # 模块检查、构建、完整归档与校验
docs/                         # 架构、功能对照、选型及构建说明
build/                        # 中间输出与本地渲染截图，不提交
dist/                         # 按平台分类的可执行软件与预览 APK，不提交
```

各模块独立维护依赖。根工作区聚合核心、桌面和工具；Android 工程由 Gradle 独立解析依赖，
经 `core/portable` 生成的 gomobile AAR 复用共享核心，不把 Android 依赖混入桌面工作区。

## 开发

推荐 Go **1.27.4**，最低模块版本及固定依赖见 [构建说明](docs/构建与发布/模块检查与打包流程.md)。

```sh
go run ./tools/dev check
go run ./tools/dev check --scope android
go run ./tools/dev check android-core
go run ./tools/dev run desktop
```

启动时恢复已保存的 OAuth 登录；首次运行显示登录页。用户名使用论坛 ID。
令牌保存在 MyGo 适配的 Windows Credential Manager、macOS Keychain 或 Linux Secret Service；
关闭“记住登录”可仅在本次进程使用令牌。普通配置文件不保存令牌或密码。

草稿与最近 100 条阅读历史按账号保存。偏好及本地内容位于系统用户配置目录下的
`BYR-Client/state.json`；可通过 `BYR_DATA_DIR` 指定测试目录。
`BYR_BASE_URL` 仅用于开发或本地接口测试，默认连接北邮人论坛。

## 构建与产物

```sh
go run ./tools/dev build desktop --target windows/amd64 --installer
go run ./tools/dev build desktop --target linux/amd64
go run ./tools/dev build desktop --target darwin/arm64
go run ./tools/dev build android
go run ./tools/dev e2e android --serial <adb-serial>
```

```text
dist/desktop/windows-amd64/
  app/BYR Client.exe
  app/FONT-LICENSE.txt
  BYR-Client-windows-amd64.zip
  BYR-Client-windows-amd64-setup.exe
  manifest.json
dist/android/
  BYR-Client-android-arm64.apk
  FONT-LICENSE.txt
  manifest.json
```

Windows 使用 `--installer` 生成 setup 安装程序；安装包未做代码签名，SmartScreen 仍可能提示
“未知发布者”，需要发布签名证书才能消除。桌面 ZIP 包含完整运行目录和字体许可证。跨平台编译不代替目标系统运行验收。
Android 预览 APK 使用包名 `cn.byr.bbs.byrclient`、ARM64、debug 签名；E2E 变体使用
`cn.byr.bbs.byrclient.e2e`，安装和清数据只针对该包。构建前需要 `ANDROID_HOME`、NDK
`28.2.13676358` 与 JDK 17+；在提供发布签名密钥前不会作为正式商店版本。

- [开发文档导航](docs/文档导航.md)
- [迁移功能对照与验收边界](docs/总体架构/功能迁移与验收范围.md)
- [架构与设计模式](docs/总体架构/项目架构与运行流程.md)
- [Android 原生客户端与真机测试方案](docs/客户端/安卓/原生客户端与真机测试方案.md)
- [Android 客户端与实机验证记录](docs/客户端/安卓/客户端与实机验证记录.md)
- [Android 工程与命令](apps/android/README.md)
- [历史：Android 界面框架选型](docs/客户端/安卓/界面框架选型.md)
- [构建流程](docs/构建与发布/模块检查与打包流程.md)

测试使用本地模拟服务，不需要真实论坛账号，不会向线上发布帖子或发送站内信。
本机默认 Go 代理不可用时，可在当前 PowerShell 临时设置
`$env:GOPROXY = 'https://goproxy.cn,direct'`，项目不修改全局 Go 环境。
