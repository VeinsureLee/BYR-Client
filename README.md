<div align="center">

<img src="icon.png" alt="BYR Client" width="96" height="96" />

# BYR Client

**北邮人论坛第三方客户端。带着楼层问 AI，顺手刷帖、看图、聊私信。**

<p>
  <a href="https://github.com/VeinsureLee/BYR-Client/stargazers">
    <img src="https://img.shields.io/github/stars/VeinsureLee/BYR-Client?style=for-the-badge&logo=github&label=Stars&color=2563EB" alt="GitHub Stars" />
  </a>
  <a href="https://github.com/VeinsureLee/BYR-Client/network/members">
    <img src="https://img.shields.io/github/forks/VeinsureLee/BYR-Client?style=for-the-badge&logo=git&label=Forks&color=0EA5E9" alt="GitHub Forks" />
  </a>
  <a href="https://github.com/VeinsureLee/BYR-Client/releases">
    <img src="https://img.shields.io/github/v/release/VeinsureLee/BYR-Client?style=for-the-badge&logo=rocket&label=Release&color=10B981" alt="Latest Release" />
  </a>
  <a href="https://github.com/VeinsureLee/BYR-Client/actions/workflows/ci.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/VeinsureLee/BYR-Client/ci.yml?style=for-the-badge&logo=githubactions&label=CI" alt="CI Status" />
  </a>
</p>

<p>
  <a href="https://awesomemygo.dev/apps/byr-client">
    <img src="https://awesomemygo.dev/badge.svg" alt="Listed on Awesome MyGo" />
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-Jetpack_Compose-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android Jetpack Compose" />
  <img src="https://img.shields.io/badge/AI-Kimi_%7C_GLM_%7C_DeepSeek-6366F1?style=flat-square&logo=openai&logoColor=white" alt="AI Models" />
  <img src="https://img.shields.io/badge/Core-Go_1.27-00ADD8?style=flat-square&logo=go&logoColor=white" alt="Go Core" />
  <img src="https://img.shields.io/badge/Desktop-MyGo-0078D6?style=flat-square&logo=windows&logoColor=white" alt="Desktop MyGo" />
</p>

<p>
  <a href="https://veinsurelee.github.io/BYR-Client/">项目官网</a>
  ·
  <a href="https://awesomemygo.dev/apps/byr-client">Awesome MyGo 收录页</a>
  ·
  <a href="https://github.com/VeinsureLee/BYR-Client/releases">下载 v0.6.4</a>
  ·
  <a href="#论坛里的-ai-问答">AI 问答</a>
  ·
  <a href="#日常阅读与交流">论坛体验</a>
  ·
  <a href="#平台与测试状态">平台说明</a>
  ·
  <a href="#开发与构建">本地构建</a>
  ·
  <a href="#赞助">赞助</a>
</p>

</div>

---

## 论坛里的 AI 问答

把大模型与论坛上下文自然衔接在一起：读到哪一层就能直接追问，也可以让 AI 去浏览十大、查看版面热度、检索你收藏或读过的帖子。

AI 问答与手势演示来自 v0.6.4 之后的开发版。截图和录屏里的账号、帖文、私信及 AI 回答使用本地虚构数据。

- **带着楼层或用户直接开问**：读帖遇到长文、热议或陌生概念，在楼层上左滑（桌面端点击楼层「问 AI」）即可带上该楼内容开启新对话，并给出贴合当前内容的推荐问法；在用户主页也能一键围绕公开资料与发帖记录提问。回答中提到的帖子、楼层和用户均生成可点击链接，点一下直接跳回原处。
- **实时查论坛，也可连外网**：内置只读论坛检索工具，AI 可按需查询今日十大、各版面实时热度、关键词或作者搜帖、多页楼层正文，以及当前登录账号自己的收藏夹与最近阅读历史；需要补充外部信息时可随时开启联网搜索。所有论坛工具均为只读，不会代发帖或修改账号数据。
- **切走不断流，回来接着看**：等待生成时可以切回论坛继续刷帖，或打开其他历史对话；后台会话会持续流式输出并定时保存进度，切回后无缝衔接实时生成，即使意外中断也能保留已输出的内容。Android 端在对话页顶部轻轻下拉即可展开历史会话抽屉，单手切换毫不费力。
- **顺手记住模型与偏好**：支持接入 Kimi、GLM、DeepSeek 及自定义 OpenAI 兼容接口，自动沿用上一次使用的模型，切换轻快自然；支持长期记忆、回复详略与语气偏好设置。自备的 API Key 与论坛登录令牌均由系统凭据库或本地加密存储保管，多账号之间的历史与记忆彼此独立。

<div align="center">
<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/assets/demo-ask-ai.gif" width="330" alt="读帖左滑问 AI，带引用开新对话并流式回答" />
      <br />
      <sub>读帖左滑「问 AI」，带引用开新对话</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/assets/demo-ai-history-curtain.gif" width="330" alt="顶部下拉呼出历史与记忆抽屉后返回对话" />
      <br />
      <sub>顶部下拉呼出历史与记忆，再返回对话</sub>
    </td>
  </tr>
</table>
</div>

---

## 日常阅读与交流

在简洁克制的界面上更进一步，把每天高频使用的刷帖、看图、回帖和私信打磨得干净顺手。

- **连贯的浏览与阅读记忆**：覆盖今日十大、聚焦主帖动态的时间线、收藏版面与全部分区；帖内底部即可快捷回复，点亮收藏星标伴有轻巧的自动隐退提示。无论从列表看帖返回，还是在个人主页翻看历史发帖后退回，都能准确回到刚才停下的阅读位置。
- **纯净的全屏看图与媒体**：点击帖子配图即进入全屏视图，界面只保留退出与保存，把整个屏幕留给图片本身；轻点屏幕即可隐退按钮，双指自由缩放，原比例下左右滑动顺畅退出。同时支持帖内音频播放条与发帖附件上传。
- **聊天式的站内私信**：站内信按联系人聚合成清爽的对话流，底部常驻输入框与快捷发送栏，内置经典、悠嘻猴、兔斯基、洋葱头四组共 201 枚原版论坛表情；移动端点击空白处或滑动列表即可自然收起键盘与面板。
- **可定制的导航与四套配色**：Android 端底部导航栏支持长按拖拽排序与按需隐藏；内置北邮蓝、松针绿、暮紫、奶龙黄四套主题并适配深浅色模式。支持保存多个论坛账号一键切换，草稿、阅读历史与会话状态按账号严格隔离。

<div align="center">
<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/assets/android-feed.png" width="210" alt="今日十大与可自定义底栏" />
      <br /><br />
      <sub>今日十大<br />与可自定义底栏</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/android-ai-chat.png" width="210" alt="AI 问答结果页，含工具检索条与引用跳转" />
      <br /><br />
      <sub>AI 问答结果页<br />工具检索条 + 引用跳转</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/android-reader.png" width="210" alt="帖内图文混排阅读" />
      <br /><br />
      <sub>帖内图文混排<br />与阅读工作区</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/android-pm-themes.png" width="210" alt="聊天式私信与表情面板" />
      <br /><br />
      <sub>聊天式私信<br />与表情面板</sub>
    </td>
  </tr>
</table>
</div>

---

## 平台与测试状态

项目当前集中精力打磨 **Android 客户端** 的日常交互与移动端体验；**Windows 桌面端**作为辅助端跟进维护；其他平台暂未经过实机端测，使用前请留意：

| 平台 | 实现方式 | 当前投入与定位 | 实际测试状态 |
| --- | --- | --- | --- |
| **Android** | Kotlin + Jetpack Compose + gomobile AAR | **当前主要维护端**，优先迭代移动端手势与阅读细节 | 提供 ARM64 APK；已完成模拟器与真机日常使用验证 |
| **Windows** | MyGo v0.9.1（[Awesome MyGo 收录](https://awesomemygo.dev/apps/byr-client)） | **桌面辅助维护**，开发版提供宽屏阅读与流式 AI 问答 | 已通过本地单测与原生窗口验证，发布 x64 安装包 |
| **macOS** | MyGo v0.9.1 | 仅提供跨平台构建产物 | CI 自动打包 Universal 压缩包，**尚未跑过实机端测** |
| **Linux** | MyGo v0.9.1 | 仅提供跨平台构建产物 | CI 自动打包 x64 便携包，**尚未跑过实机端测** |
| **iOS** | — | **暂未开发** | 无客户端产物，**未进行端测**（纯 Go 核心已解耦，预留后续扩展基础） |

支持的 Android 和桌面客户端会在启动时检查 GitHub Releases。发现适用于当前设备的新版时会询问是否下载，确认后由浏览器打开对应的更新包。也可以在应用的「设置 → 关于」手动检查客户端更新。Android 覆盖安装要求新旧 APK 使用兼容的签名证书。

<div align="center">
  <img src="docs/assets/desktop-ai-workspace.webp" width="760" alt="Windows 桌面端 AI 问答工作区" />
  <br /><br />
  <sub>浅色北邮蓝主题下的桌面端 AI 问答工作区：左侧历史对话栏，右侧带工具检索折叠条、Markdown 排版与帖子引用标签的回答</sub>
</div>

---

## 架构与目录

双端共享一套零 UI 耦合的纯 Go 标准库核心（`core/`），统一承载论坛协议、OAuth 会话刷新、全站检索、UBB 解析以及 AI Agent 工具与记忆持久化；Android 端通过 `core/portable` 编译为 gomobile AAR 调用，桌面端直接组合核心与系统凭据/文件适配器。

<details>
<summary>展开查看目录结构</summary>

```text
core/
  forum/                      # 论坛 HTTP 协议、JSON 模型、认证与附件
  application/                # 会话、发帖、私信、AI Agent 工具与记忆用例
  internal/aihttp/            # OpenAI 兼容 SSE 流式请求与站外检索客户端
  local/                      # 按账号隔离的草稿、阅读历史、偏好与存储
  content/                    # UBB 正文解析、媒体标记与编辑操作
  resources/                  # 201 枚原版 GIF 表情与共享中文字体
  portable/                   # gomobile AAR 门面，供 Android 复用共享核心
apps/
  android/                    # Kotlin + Jetpack Compose 原生 Android 客户端
  desktop/                    # MyGo 桌面客户端
site/                         # GitHub Pages 项目展示网站
tools/                        # 模块检查、AAR/客户端构建与打包工具
docs/                         # 架构设计、功能覆盖明细与构建发布文档
build/                        # 构建中间产物（不提交）
dist/                         # 打包生成的安装包与 APK（不提交）
```

</details>

---

## 开发与构建

开发环境推荐 Go **1.27.4**；构建 Android 客户端需准备 **JDK 17**、`ANDROID_HOME` 与 NDK `28.2.13676358`。详细依赖版本与打包说明见 [模块检查与打包流程](docs/构建与发布/模块检查与打包流程.md)。

```sh
# 运行测试与静态检查
go run ./tools/dev check
go run ./tools/dev check --scope android
go run ./tools/dev check --scope desktop

# 构建 Android APK
go run ./tools/dev build android

# 运行或打包 Windows 桌面端
go run ./tools/dev run desktop
go run ./tools/dev build desktop --target windows/amd64 --installer
```

<details>
<summary>展开查看产物路径、数据存储与注意事项</summary>

```text
dist/android/
  BYR-Client-android-arm64.apk
  FONT-LICENSE.txt
  manifest.json

dist/desktop/windows-amd64/
  app/BYR Client.exe
  app/FONT-LICENSE.txt
  BYR-Client-windows-amd64.zip
  BYR-Client-windows-amd64-setup.exe
  manifest.json
```

- **凭据与本地数据**：OAuth 令牌与 AI API Key 交由系统凭据库或本地加密存储保管，不写入明文配置文件；偏好、草稿、最近 100 条阅读历史及 AI 对话数据存放在系统用户配置目录下的 `BYR-Client/` 中（可通过 `BYR_DATA_DIR` 指定测试目录）。
- **测试安全**：仓库内自动化测试均连接本地模拟服务，无需真实账号，也不会向线上发帖或发信；`BYR_BASE_URL` 仅用于本地调试。
- **签名说明**：Windows 安装包未做商业代码签名，首次运行 SmartScreen 可能提示确认；Android APK 当前采用 debug 签名（包名 `cn.byr.bbs.byrclient`）。
- **Go 代理**：若本机默认代理访问缓慢，可在当前终端临时设置 `GOPROXY=https://goproxy.cn,direct`。

</details>

## 文档索引

- [开发文档导航](docs/文档导航.md)
- [架构与运行流程](docs/总体架构/项目架构与运行流程.md)
- [论坛接口与双端覆盖明细](docs/共享核心/论坛接口与双端覆盖明细.md)
- [功能迁移与验收范围](docs/总体架构/功能迁移与验收范围.md)
- [Android 工程与命令](apps/android/README.md) · [原生客户端与真机测试方案](docs/客户端/安卓/原生客户端与真机测试方案.md) · [实机验证记录](docs/客户端/安卓/客户端与实机验证记录.md)
- [模块检查与打包流程](docs/构建与发布/模块检查与打包流程.md)
- [更新日志](docs/构建与发布/更新日志.md)

## 赞助

如果 BYR Client 对你有帮助，欢迎通过支付宝扫码或微信赞赏支持项目的开发与维护。[项目赞助页](https://veinsurelee.github.io/BYR-Client/sponsor/)

维护者可按以下路径放置收款码图片。网站发布后，点击对应按钮即可在弹窗中显示二维码。

- 支付宝 `site/assets/alipay-sponsor.png`
- 微信赞赏 `site/assets/wechat-appreciation.png`

---

<div align="center">
<sub>BYR Client 为开源非官方北邮人论坛客户端 · 当前版本 v0.6.4</sub>
</div>
