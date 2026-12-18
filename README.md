<p align="center">
  <img src="docs/app-icon.png" width="112" alt="PulseNews Icon" />
</p>

<h1 align="center">今日热讯 (PulseNews)</h1>

<p align="center">
  <b>纯前端、无自建后端的原生 Android 全球 AI 与国际热点资讯客户端</b><br />
  Serverless, Pure-Client Android Global AI &amp; Tech News Reader
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Compose" />
  <img src="https://img.shields.io/badge/Min%20SDK-26%20(Android%208.0)-3DDC84?logo=android&logoColor=white" alt="Min SDK 26" />
  <img src="https://img.shields.io/badge/Backend-Zero%20%2F%20Pure%20Client-F85959" alt="Serverless" />
  <img src="https://img.shields.io/badge/License-MIT-green.svg" alt="MIT License" />
</p>

---

## 项目简介

**今日热讯 (PulseNews)** 是一款完全运行在 Android 设备本地的全球资讯与 AI 前沿动态阅读器（`com.pulse.news`）。**无需搭建任何后端服务器、默认免填任何 API Key**，安装后即可直接并发聚合全球 27 个主流科技媒体、AI 官方实验室、开发者社区与国际新闻源，支持全网近 30 天实时检索、多级高拟人 AI 与免 Key 自动容灾中文翻译、全球边缘图片加速、原网页双语对照阅读与离线收藏管理。

---

## 核心特性

### 1. 免 Key 直连 · 27 个国际资讯与 AI 生态源（33 条并发抓源通道）

| 分类 | 内置数据源 | 实现适配器 |
| :--- | :--- | :--- |
| **国际 AI 科技媒体** | TechCrunch AI、The Verge AI、WIRED AI、MIT Technology Review、VentureBeat AI | `GlobalDirectRssAdapter` |
| **AI 公司与实验室官方** | OpenAI、Google DeepMind、Anthropic、NVIDIA、Meta AI、DeepSeek、通义千问 (Qwen 中/英) | `GlobalDirectRssAdapter` |
| **开发者与社交社区** | X (Twitter)、Hacker News (Algolia API)、Reddit (`r/LocalLLaMA` / `r/artificial`)、GitHub Trending (+ Search API)、Hugging Face (Blog + Daily Papers) | `GlobalDirectRssAdapter`<br>`AiDeveloperCommunityAdapter` |
| **国际多语种主流媒体** | BBC 中文、BBC World、联合国新闻、德国之声、纽约时报中文网、CNBC World、France 24 | `GlobalDirectRssAdapter` |
| **全网公开聚合引擎** | Google News RSS (US/Global)、Bing News RSS (`format=RSS`)、GDELT 2.0 Doc API | `GoogleNewsRssAdapter`<br>`BingNewsRssAdapter`<br>`GdeltDocApiAdapter` |
| **可选自定义搜索与翻译增强** | 支持在设置面板按需填入 **NewsAPI / GNews / Tavily** 搜索 Key，以及 **硅基流动 / DeepSeek / 通义千问 / DeepL** 高拟人翻译 Key，不填时默认源 100% 可用 | `OptionalApiKeySearchAdapter`<br>`MultiEngineNewsTranslator` |

### 2. 多级高拟人 AI 编译（可选大模型 / DeepL）+ 免 Key 三引擎自动容灾 + 网页双语精读
- **Tier-0 高拟人翻译增强（可选配置，默认免 Key 开箱即用）**：
  - 在顶栏设置面板支持一键切换 **硅基流动免费 `Qwen/Qwen2.5-7B-Instruct`**、**DeepSeek-V3 (`deepseek-chat`)**、**阿里云通义千问 (`qwen-turbo`)** 等 OpenAI 兼容大模型（以科技媒体主编级自然中文意译英文资讯），也支持填入 **DeepL API Key**（自动识别 Free / Pro 端点）。
- **内置免 Key 三引擎自动容灾 + AI 术语自动纠偏（`MultiEngineNewsTranslator`）**：
  1. **主引擎**：Google Translate JSON 批量接口（`translate.googleapis.com` / `clients5.google.com`），配合 5 分钟熔断冷却机制。
  2. **700ms 竞速并行兜底**：微软必应 / Edge 网页 LLM 翻译通道（`cn.bing.com` → `/ttranslatev3`），直连国内网络免代理可用。
  3. **第三兜底**：有道移动版（`m.youdao.com/translate`）+ MyMemory REST 接口，超过 1800 字符的长段自动按句切分再无损拼接。
  4. **AI / 科技专有名词译后润色 + 中英双语检索扩展**：自动纠偏 `Hugging Face`、`智能体`、`Computer Use`、`Transformer` 等行业术语；输入中文关键词（如“英伟达 芯片”）时自动翻译扩展英文关键词并发检索国际源。
- **「原文网页」内置翻译与防弹窗（`WebPageTranslationBridge` + `NewsWebViewSupport`）**：
  - 通过 `@JavascriptInterface` 在 WebView 内执行 DOM 级整页翻译，支持顶部一键切换 **「中文译读」 / 「双语对照」 / 「英文原版」**，并支持动态 SPA 页面（`MutationObserver` 增量补翻）。
  - 内置广告与付费墙域名拦截、`systemGestureExclusion` 全高度防侧滑误退出保护、多级 `BackHandler` 与一键 **「去弹窗」** 清理遮罩及解锁页面滚动。

### 3. 秒级刷新、下滑连续加载与物理弹性拉伸体验
- **冷启动渐进流 + 热刷新原子替换**：首次空库安装 ~0.6 秒流式呈现第一批热点；已有缓存时二次下拉在后台收齐新批次后一次性切换，彻底避免中途重排跳动。
- **内嵌式无遮挡刷新提示条**：刷新状态与更新结果提示条位于领域分类栏下方内嵌平滑展开与自动收起（`expandVertically` / `shrinkVertically`），绝不遮挡首条新闻标题与阅读视线。
- **后台预烘焙 + 240 条曝光轮换**：在你阅读当前 20 条的同时，后台预翻译并预嗅探接下来 40 条未读候选；连续下拉优先推荐未读新资讯，并支持 **下滑至底部自动续载**（上限 200 条）。
- **物理弹性拉伸容器（`ElasticRefreshBox`）**：基于 Compose `NestedScrollConnection` + `Animatable` 阻尼算法与 `Spring` 弹簧物理反馈，支持下拉阻尼位移/缩放旋转 Lottie 动效、过阈值震动提示及触底上拉回弹。

### 4. 多媒体嗅探播放、全球边缘图片加速、定时调度与防误触收藏
- **富媒体嗅探、全球 WebP 边缘兜底与双模视频（`JsoupMediaMetadataExtractor` + `ImageUrlFallbackResolver` + `DualModeVideoPlayer`）**：
  - RSS 阶段过滤非图片 `<media:content>` 并为 WordPress 超大原图自动追加 `?w=720` 缩略加速；客户端采用精准 `Referer` 策略与高并发图片连接池，结合 **Coil 3**（`120MB` 磁盘缓存 + `25%` 内存缓存）快速渲染。
  - 首选直链加载失败时，通过 `ImageUrlFallbackResolver`（`wsrv.nl` Cloudflare 全球 WebP 边缘代理）自动二次重试；确认死链则优雅折叠回纯文本卡片，杜绝空白灰框。
  - `.mp4`/`.m3u8` 直链走 **Media3 ExoPlayer** 原生流播，网页视频走硬件加速全屏 `WebView` 兜底。
- **本地领域自动标注（`KeywordWeightedDomainClassifier`）**：100% 文章自动标注 `科技·AI`、`财经`、`国际`、`社会`、`娱乐`、`体育`、`汽车`、`健康`、`军事`、`综合` 十类彩色胶囊标签，支持按领域筛选。
- **双保险三时段刷新（`HotNewsRefreshScheduler`）**：每天 `09:00`、`12:00`、`19:00` 由 `WorkManager` 链式后台调度（含重启广播自恢复），并在每次回到前台（`ON_RESUME`）检测跨时段自动补偿更新。
- **本地持久化与防误触收藏（`RoomFavoriteNewsStore`）**：完整快照持久化在 Room；点击已收藏红心弹出二次确认弹窗，「我的收藏」页改为二段式左滑抽屉确认删除并附带长时「撤销」Snackbar。

---

## 架构概览

项目遵循 **Deep Modules & Seams** 架构准则，核心业务逻辑均封装在接口之后，UI 层（Jetpack Compose）仅消费单向数据流 `StateFlow`（详见 [ARCHITECTURE_AND_SEAMS.md](docs/ARCHITECTURE_AND_SEAMS.md)）：

```mermaid
flowchart TD
    UI["Compose UI (Home / Search / Favorites / Detail)"] --> VM["ViewModels (UDF StateFlow)"]
    VM --> Scheduler["HotNewsRefreshScheduler (WorkManager + ON_RESUME + LoadMore)"]
    VM --> Fav["FavoriteNewsStore (Room Snapshot)"]
    Scheduler --> Gateway["NewsAggregationGateway (Pool Cache + Fast Quorum + Pre-bake)"]
    VM --> Gateway
    Gateway --> Adapters["27 Sources (GlobalDirectRSS / AiDevCommunity / Google / Bing / GDELT / Keys)"]
    Gateway --> Classifier["DomainClassifier"]
    Gateway --> Media["MediaMetadataExtractor (Jsoup OpenGraph)"]
    Gateway --> Translator["MultiEngineNewsTranslator (Optional LLM & DeepL / Google / Bing LLM / Youdao)"]
    UI --> WebBridge["WebPageTranslationBridge + NewsWebViewSupport"]
    WebBridge --> Translator
```

---

## 目录结构

```text
app/src/main/java/com/pulse/news/
├── data/
│   ├── favorite/          # FavoriteNewsStore 接口与 Room 实现
│   ├── gateway/           # NewsAggregationGateway 与 6 大资讯适配器、时间解析、Dice 去重
│   ├── local/             # Room Database (v2)、HotNewsDao、FavoriteNewsDao、DataStore
│   ├── media/             # JsoupMediaMetadataExtractor OpenGraph/HTML5 媒体嗅探
│   ├── network/           # OkHttp 工厂（精准防盗链策略与高并发图片连接池）与可取消挂起扩展
│   ├── scheduler/         # 09:00 / 12:00 / 19:00 时段调度与开机广播接收器
│   └── translation/       # MultiEngineNewsTranslator（可选 LLM / DeepL + 三引擎容灾与术语润色）
├── di/                    # 纯手动依赖注入容器 AppContainer
├── domain/                # 领域模型、OptionalApiKeys、NewsDomain 分类枚举与加权分类器
└── ui/                    # Home / Search / Favorites / Detail 屏幕、WebP 图片兜底与弹性动效组件
```

---

## 本地编译与测试

### 环境要求
- **JDK**: 17 或 22（如本机默认 JDK 版本不同，请设置 `JAVA_HOME`）
- **Android SDK**: Compile SDK `35` / Build Tools `35.0.0` / Min SDK `26`
- **Gradle**: 项目内置 `./gradlew`（Windows 下为 `.\gradlew.bat`）

### 运行单元测试与打包 Debug APK

```bash
# 1. 在项目根目录运行全部单元测试（9 个测试类共 27 项测试）
./gradlew testDebugUnitTest

# 2. 构建 Debug APK（输出至 app/build/outputs/apk/debug/app-debug.apk）
./gradlew assembleDebug
```

Windows PowerShell 示例：

```powershell
$env:JAVA_HOME = "<你的 JDK 17/22 路径>"
.\gradlew.bat clean testDebugUnitTest assembleDebug --console=plain
```

> 若从网络拉取依赖需要镜像配置，请参考 [settings.gradle.kts](settings.gradle.kts) 中的仓库声明。

---

## 开源协议与免责声明

- **开源协议**：本项目基于 [MIT License](LICENSE) 开源。
- **版权与免责声明**：
  1. 本应用为纯客户端开源信息聚合工具，不提供、不存储、不托管任何第三方新闻或音视频内容；所有资讯标题、正文、图片与视频版权均归原发布媒体、官方博客、社区或原作者所有。
  2. 项目内涉及的公开 RSS/Atom 订阅及开放 API 仅用于个人技术学习与信息聚合阅读，如有源站点限制访问，请遵守目标站点的使用条款与 Robots 规范。
  3. 本项目为独立开源项目，名称与界面交互与任何商业新闻平台或注册商标均无关联或授权关系。
