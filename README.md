# 小白龙输入法 · WhiteDragonIME

**不止于输入，亦是人与 AI 交互的另一种可能。**

小白龙输入法是一款由开发者主导设计，在 ChatGPT、Codex 等人工智能工具的深度协助下开发的开源 Android 中文输入法。项目起源于 WhaleIME，Rime / librime，Fcitx5 for Android，Trime，YuyanIME等输入法，基于 Rime 输入引擎，并持续吸收优秀开源项目的技术理念与设计经验。

小白龙希望在保证传统输入法流畅性、离线可用性及个性化体验的基础上，进一步探索输入法在移动操作系统中的可能性。

## 核心特色

- **本地离线输入**：基于 Rime 输入引擎，基础文字输入不依赖云端 AI 服务。
- **内嵌 AI 交互**：将 AI 对话、内容生成、文本处理及多模态交互融入输入法，无需频繁切换应用。
- **Agent 智能协作**：探索利用 Android 无障碍服务等系统能力，使 AI 在用户授权下感知屏幕内容、理解当前应用环境，并协助完成跨应用操作。
- **AI 与输入系统融合**：探索从智能候选、上下文理解到内容生成和操作执行的深层协作，使 AI 不仅能够回答问题，也能够参与实际交互过程。
- **内嵌浏览器**：在输入法内部完成网页浏览、信息检索及相关操作，减少应用切换。
- **多功能工具面板**：集成计算器、剪贴板、笔记、小游戏等实用功能，拓展键盘的使用场景。
- **高度个性化**：支持键盘主题、布局、尺寸、交互反馈及扩展功能的自定义。
- **性能与隐私**：持续优化核心输入链路，尽可能降低输入延迟，并将联网 AI 功能与基础输入功能解耦。

## 为什么是输入法？

输入法是移动操作系统中少数能够在大量应用场景下被随时调用的交互组件。

传统输入法主要负责将用户的触摸操作转换为文字，而小白龙希望进一步探索这一入口的价值：让用户在不离开当前应用的情况下，调用 AI、获取信息、处理内容、使用工具，并在授权范围内与当前应用进行智能协作。

我们希望逐步将输入法从单纯的文字输入工具，拓展为一个轻量、开放、随时可调用的人机交互平台。

## 关于 AI 辅助开发

小白龙本身也是一次人类与人工智能深度协作的软件开发实践。

从产品构想、功能设计、技术研究，到代码编写、架构重构、性能优化及问题修复，ChatGPT 与 Codex 贯穿了项目的研发过程，DeepSeek 等 AI 工具也参与了部分开发工作。

项目由开发者主导设计、决策与维护。AI 不仅是小白龙所提供的功能，也是小白龙得以诞生和持续演进的重要技术伙伴。

“小白龙”这一名称亦源于开发者为 ChatGPT 赋予的虚拟小白龙娘形象，以此纪念这段人与 AI 共同创造软件的经历。

## 开源理念

小白龙尊重开源社区的技术积累，感谢 WhaleIME、Rime 以及所有为项目提供技术基础与设计启发的开源开发者。

项目自身有权授权的原创成果采用 MIT License，欢迎学习、使用、修改、分享及二次开发。第三方组件遵循各自的许可证。

小白龙仍处于持续开发阶段，部分功能和技术方向尚在完善。欢迎提出建议、报告问题及参与贡献。

希望它不仅能够成为一款好用的输入法，也能为移动端 AI 交互提供一些有价值的探索。

## 安装与使用

安装 APK 后，打开应用并在系统设置中启用「小白龙输入法」。在普通文字框打开键盘，
点顶部「DS」，首次使用时填写 DeepSeek 开放平台的 API Key。

聊天面板支持中文提问、粘贴文本、流式思考与回复、多轮追问、复制和插入。
DS 与 Agent 共用 DeepSeek 的网页搜索和读取工具，可按问题自动查找资料。使用现有 API Key，成功的联网工具请求由 DeepSeek 按次计费。
DS 面板跟随当前键盘主题，包括自定义背景与幻彩背景，消息卡片保留可读底色。
可在 DS「更多 → 设置」提前授权照片访问，然后点「图片」在输入法面板内选一张本机照片，预览后再发送。
Android 14 及以上可选择仅授权指定照片。有图的对话使用 Flash，后续可以继续就图提问。
点聊天顶部的箭头可展开或收起面板。聊天展开默认约为 3/4 屏，选图／选文件默认半屏。
从应用首页或 DS「更多」进入「DeepSeek 设置」调整两项比例，选图／选文件也可保持当前高度。
在 DeepSeek 设置开启「所有文件访问」后，点「文件」可在面板内浏览共享存储并选择 PDF、Word、PPT、Excel 或常见文本文件。也可以只授权指定文件夹。
文件随发送操作上传至 DeepSeek Files API，使用 Flash 回答。上传文件在服务器上保留 30 天。
首次点 DS「截」后按系统提示同意共享。在同一共享会话内，再点「截」即取一帧并作为图片发到发起截图的对话，保留当前草稿。
可以通过 DS「更多 → 结束截图共享」或截图通知停止。共享结束后，下次截图需重新确认。
可在顶部切换 Flash / V4 Pro 和关闭 / 低 / 高 / 最高推理强度。
Agent 顶部的「%」可分别设置对话 Agent 和手机操作 Agent 的思考强度，两项默认关闭。
普通输入与聊天草稿分别编辑，聊天内容仅在点击发送时直连 DeepSeek 官方 API。
点「对话」可以新建、切换和删除本地会话。在「主题与外观」首页点「幻彩」即可应用。
应用需要 Android 13 或更新版本。

贡献者可按下方构建说明本地编译。 [发布与签名](RELEASING.md) · [项目许可证](LICENSE) · [第三方开源声明](THIRD_PARTY_NOTICES.md)

点键盘上 DS 旁的纹路圆点可打开内置浏览器。空白页跟随当前键盘配色。在地址栏打开 HTTPS 网页或用 Bing 搜索，可切换手机和桌面模式。
面板使用与 [Fulguris](https://github.com/Slion/Fulguris) 同类的 Android WebView，浏览器地址栏使用输入法自己的输入连接。
点击网页表单中的文字输入框时，输入法会使用 WebView 提供的编辑连接。点地址栏可继续输入网址，点键盘底部的下箭头可收起键盘。

浏览器的「更多」包含收藏当前页、桌面模式、刷新、复制网址和高度。点「收藏夹」可搜索、打开、编辑和删除本机收藏。默认搜索引擎为 Bing。

三横杠菜单提供科学计算器、2048、扫雷及数独。计算器可从历史重用结果，也可复制或直接插入当前输入框。游戏进度保存在本机，顶部箭头可调整当前面板高度。
三横杠菜单的「笔记」在键盘内打开，支持自动保存、分类、标签、置顶和搜索。编辑时可用原键盘输入，顶部箭头调整面板高度。支持预览 Markdown、插入正文，以及通过系统文件选择器导入或导出 UTF-8 Markdown 和 TXT。DS 回复、Agent 结果、浏览器文字选区和剪贴板均有「存为笔记」入口。笔记默认存放在本机。Agent 的「+」中可以开启或关闭笔记权限，默认开启。明确要求时才读取，读取内容可能发给 DeepSeek。主菜单卡片可长按拖动，松手后保存顺序。
笔记的架构参考 [Markleaf](https://github.com/jeiel85/markleaf-android)，纯文本文件交互参考 [Markor](https://github.com/gsantner/markor)，标签和置顶交互参考 [Notally](https://github.com/OmGodse/Notally)。实现复用本项目的 Compose、Room 和 Markdown 组件。

DS 草稿支持光标、文本选择和中文组合输入。完成的 AI 回复按 Markdown 显示，可复制原文、纯文本或单独复制代码。HTTPS 链接在内置浏览器打开。

在 DS 标题栏选择「Agent」可用 DeepSeek Flash 操作当前输入框。Agent 共用 DS 输入栏的图片、文件、拍照、截屏和粘贴入口，各自保存附件和对话。主动进入 Agent 后，输入、发送和剪贴板等内置工具可以直接执行。工具读取的文字会发送到 DeepSeek，并随 Agent 会话保存在本机。切换输入框或收起键盘时会停止涉及宿主编辑器的任务。相机、截屏和文件仍遵循 Android 权限。

点 Agent 标题栏的「引用输入框」，可把当前应用输入框的文字加入草稿，点击发送前可编辑。也可以直接让 Agent 读取或修改当前输入框。单次读取最多返回 4000 字符，密码等敏感输入框会被跳过。

在 DS／Agent 切换旁打开「手机操作」并完成 Android 无障碍授权后，可在同一个 Agent 对话中请求操作手机。普通聊天和附件仍可用。让它在当前输入框写字会优先使用输入法的文字工具；打开应用或操作页面等任务交给手机执行流程。开关默认关闭，与「权限管理」共用状态。关闭时停止当前手机任务，保留系统授权。

开启「手机操作」即授权 Agent 在用户发起的任务内直接执行所支持的动作。对话中的「任务详情」可查看进度、暂停、继续和终止。系统通知已开启时，通知中也提供这些控制。

Agent 会根据实时无障碍连接状态提供读屏和手机操作工具。可以直接说「读取当前屏幕」或「给张三发微信说我到了」。执行器在界面上查找收件人、输入并检查发送结果，任务结果会回到发起它的 Agent 对话。

手机 Agent 优先向 DeepSeek 发送当前应用的可访问节点，模型请求看图时才截取可读窗口，截图不保留在聊天历史中。「权限管理」可选节点分析模型和 16、32、64 步任务上限，默认 64 步。DS 入口记住上次使用的 DS 或 Agent 模式，两边各自恢复上次对话。

「主题与外观」新增「用户1」与「用户2」。两套主题采用不同的 26 键帽圆角、间距和灰度，顶部功能栏沿用原有布局。

在「输入法安全 → 输入法守护」可以查看默认和已启用输入法、检查会话和进程退出记录、开启后台切换提醒，或打开系统选择器恢复本输入法。
生命周期记录、后台监测、开机恢复和防抢占锁定各有开关。默认后台守护会提醒切换，可用系统选择器恢复。
在「高级权限 / ADB 授权」中用系统无线调试配对码完成本应用授权，即可开启自动切回。无线调试开关和配对码由 Android 系统设置提供。已有的 Shizuku 13 及以上授权仍可用于锁定。可在守护通知中暂停锁定。

短时间反复被切走时，自动切回会等待冷却后再检查，保持开关开启。手动关闭会取消等待中的恢复，并停止防抢占专用的监听。

已配对后，可在同一页打开默认关闭的「第三方授权服务」开关。设置页会列出当前用户已安装、提供兼容 Shizuku provider 的应用。首次发现的应用默认未授权，点选后可逐个允许或撤销。应用主动发起的申请也会在这里显示。关掉开关或结束小白龙进程会关闭服务并清除本次授权。

目前支持标准 provider 接入、权限检查与审批结果、Shell 身份查询及系统 Binder 转发。依赖官方管理器包名、UserService、远程进程或 rish 的应用可能需要完整的 Shizuku 服务。
技术方案、权限矩阵和真机测试步骤见 [IME Guard](IME-GUARD.md)。

「输入性能与增强功能」可开启扩展候选、读取宿主文本联想、自动算式或 AI 增强候选，四项默认关闭。
AI 候选复用 DS 的 API Key。启用功能并允许当前应用后，用全键拼音输入至少三个字母，停顿一下即可请求候选。候选栏右侧「AI」可查看状态和额外候选。请求只发送当前拼音编码，不附带宿主正文或聊天历史。
在「权限管理」开启豆包语音输入，授予 Android 麦克风权限，填写火山引擎新版控制台的 API Key，并选择已开通的「小时版」或「并发版」。长按空格开始录音，松手上屏，向上滑约 64 dp 取消。点键盘菜单或工具栏的麦克风可持续聆听，再点输入法内任意位置结束。语音入口默认只在键盘菜单显示，可通过「定制工具栏」固定。
录音期间，音频通过加密连接实时发送到火山引擎进行识别，键盘会预览识别文字，结束后把最终结果插入原输入框。音频不写入本机文件。所用服务为[豆包实时流式语音识别 2.0](https://docs.volcengine.com/docs/doubao-voice/bidirectional-streaming-automatic-speech-recognition-websocket?lang=zh)。
相机仍需在「权限管理」开启并授予系统权限。在 DS 输入栏点「+」可选择文件或拍照。拍照在确认并发送前仅保留在本机。
[隐私说明](privacy-policy.md)列出本地数据和联网功能的处理方式。构建与发布步骤见 [发布说明](RELEASING.md)。

构建仍使用 JDK 21 和 `gradlew :app:assembleDebug`。可通过 Gradle 属性
`whalePrebuiltHandwritingDir` 指定按 ABI 分目录的同版本手写库，以复用上游 APK 内的原生库。
网络实现参考 [DeepSeek 官方 chat-demo](https://github.com/deepseek-ai/chat-demo)
和 [Chat Completions 文档](https://api-docs.deepseek.com/api/create-chat-completion/)。

## 功能特性

- **多种输入方案**：全拼 26 键、14 键（`QW/ER/TY/UI/OP · AS/DF/GH/JK/L · ZX/CV/BN/M`）、T9 九宫格、双拼（小鹤、自然码、智能 ABC、微软、搜狗、紫光六种）、笔画、英文、手写，可在键盘上随时切换。
- **拼音容错能力**：引擎原生邻键纠错（纠错项以「?」标注）、模糊音，以及 j/q/x/y 后的 v 视作 u；14 键方案有等价的键码层规则，开关实时生效。
- **智能候选与自学习**：基于白霜拼音（rime-frost）词库、随包 octagram 语法模型（`zh-hans.gram`，负责整句排序）与 23 个细胞词库（长尾补充）；支持上下文联想与日期/时间快捷候选；候选面板带读音栏筛选与「读音试打」、分段选词、长按弹层滑动选字；中文输入下还能按谐音或英文名输出希腊字母（α/β/Ω…）。用户词库自动记录选词纠偏，编码精确匹配时置顶注入，并可在设置中管理、随备份包导入导出。
- **中英混输与智能改写**：中文↔数字、中文↔字母交界自动补空格；英文补全、英文句首自动大写、英文标点后补空格；英文词条检索大小写不敏感而候选保持词库原文；聊天输入框的回车键可切换成「发送」（点击发送、长按换行）。
- **离线手写识别**：采用开源端到端手写识别方案（MobileNetV2 → NCNN INT8 量化），覆盖 GB2312 一级 3755 字，候选走与拼音一致的选词管线；笔迹粗细、识别灵敏度、停笔自动上屏均可调。模型无法加载的设备（如缺 x86_64 手写库的模拟器）会自动隐藏手写入口，上次停留在手写模式时回落到中文 26 键。
- **丰富的辅助输入**：常用语（快捷码可参与候选，默认关闭；编辑为候选栏上方的独立弹层，支持整句换行与点按定位光标）、日期时间快捷键、剪贴板历史（50~1000 条、列表/网格/瀑布流三种布局、粘贴建议）、表情 / 颜文字 / 符号面板（各自的最近使用记录）、火星文、希腊字母、简体转繁体、数字键盘上的表达式计算，以及九宫格/数字键盘的侧边符号与拼音前缀栏。
- **剪贴板内容自动失效**：复制的内容到期（30 秒~60 分钟可调，默认 10 分钟）后从系统剪贴板移除，长按粘贴也拿不到，避免敏感内容长期留在剪贴板里，被其它 APP 随意窥探；面板内每条记录实时显示剩余倒计时，最后 1 分钟换强调色提醒。可选失效后是否保留到剪贴板历史（置顶记录不受影响），关掉「保留到历史」只对之后复制的内容生效、不追溯清空已有记录。
- **灵活的键盘布局**：全键盘、14 键、九宫格、笔画、数字、符号、手写、文本编辑等多种布局；支持单手模式、悬浮键盘（可拖拽）、横屏适配、全面屏键盘优化（左/中/右功能位可配），以及常驻工具栏的长按拖拽排序；26 键/14 键的「中/EN」与「123」键位可整键互换。
- **手势与手感**：空格左右滑动移动光标（速度可调）、删除键左滑清空、上滑输入键帽小标点、长按弹层滑动选字、长按连发；键盘高度与底部留白可在「编辑键盘」浮层里直接拖动调整。
- **物理键盘支持**：外接键盘时可显示跟随光标的浮动候选栏，也可选择继续显示软键盘。
- **主题与外观定制**：23 款内置主题（简约/原生浅深色、透明浅色 + 18 档纯色色卡），自定义主题支持背景图裁剪、亮度与浅/深键帽，深色模式跟随系统；候选字号、键帽字号/粗细、按键间距、圆角、符号上滑档位等均可单独调节。
- **按键反馈**：音效与触感分别开关，支持「跟随系统」或应用内 1~5 档强度。
- **数据自主与备份**：备份包按分类导出/恢复——用户词典、学习词、剪贴板、常用语、符号、设置分组、主题、Rime 用户目录，导入时可选覆盖或合并；可定期自动备份到用户授权的目录，只保留最近 5 份。
- **声明式设置界面**：所有偏好集中管理、按元数据自动渲染，支持拼音首字母搜索、设置页内试输入悬浮球、键盘端深链跳转；首次启动展示隐私政策，未启用输入法时给出启用/切换引导。

## 设计与架构

### 模块划分

仓库为单仓多模块结构：

| 模块 | 职责 |
| --- | --- |
| `app` | 应用外壳：Application 初始化、签名/版本/ABI 配置、输入法服务与桌面入口声明，几乎不含业务代码 |
| `ime-native` | 原生引擎与引擎数据：`libwhaleime.so`、手写 CMake 工程、Rime 词典/语法模型/手写模型/字体等 assets |
| `ime-core` | 运行时与引擎：偏好、Room、主题、键盘模型、`InputDispatcher`/`DictDecoder`、Rime/HW/Custom 引擎、备份与用户词（无 Compose） |
| `ime-ui` | Compose 键盘与设置界面、Activity、`ImeService`、自动备份任务、全部应用资源 |
| `ime-vendor` | vendored 第三方源码：pinyin4j（拼音/简拼）与表达式求值，零项目依赖 |

依赖只允许向下：`app → ime-ui → ime-core → ime-vendor`；`ime-native` 是只被 `app` 以 `runtimeOnly` 打包的载荷模块（没有任何模块编译期依赖它）。

原生引擎 `libwhaleime.so` 的源码在 `ime-native/native`（librime 1.17.0 + JNI 桥接与自研插件），可用 `scripts/build-engine.ps1` 完整重建。

### 启动流程

```mermaid
flowchart TD
    A[BaseApplication.onCreate] --> B[Launcher.initData]
    B --> C0[PinyinHelper.init<br/>注入 assets/pinyindb]
    B --> C1[AppPrefs.init<br/>清理已下线的乱序17 偏好]
    B --> C2[ThemeManager.init]
    B --> C3[预热 Room 数据库]
    B --> C4[ClipboardHelper.init]
    B --> D{rime-v&lt;N&gt; 已就绪<br/>且关键产物体积校验通过?}
    D -- 否 --> E[拷贝到临时目录 → 校验 → 整体改名替换<br/>写版本标记，清理旧版本目录与旧部署产物]
    D -- 是 --> F[InputDispatcher.resetIme<br/>启动原生 Rime 引擎]
    E --> F
    F --> G[UserWordManager.load<br/>+ PhraseQuickCodeManager.load]
    G --> H[CorrectionSchema.syncFromPrefs<br/>纠错/模糊音/v≈u 落地为 custom.yaml 并按需重部署]
    H --> I[ImeEmojiCompat.init<br/>+ EmojiFont.prewarm]
    A --> J[AutoBackupScheduler.reschedule<br/>重建周期备份任务]
```

初始化分两段：`PinyinHelper`、`AppPrefs`、`ThemeManager`、Room 预热与剪贴板助手在 `initData` 里同步完成；词库安装、引擎启动、用户词与常用语索引、纠错补丁、表情兼容与字体预热丢进单线程池串行执行。词库安装走「临时目录 + 体积校验 + 整体改名」的原子流程，拷贝中断不会留下半套数据，下次启动重来。

### 输入数据流

界面与引擎之间只有一条通路：按键经 `KeyDispatcher` 判定后交给 `InputDispatcher`，再由它驱动各引擎。候选状态只有 `DictDecoder` 里的一份不可变快照（`candidateState`），Compose 界面订阅渲染，不设第二个状态通道。

```mermaid
flowchart LR
    A[按键事件<br/>Compose 键区 / 物理键盘] --> B[KeyDispatcher<br/>按键判定与选词]
    B --> C[InputDispatcher<br/>唯一的分发枢纽]
    C --> D[RimeEngine<br/>候选、键码还原（九键/14键）、分段选词、希腊字母]
    C --> H[HWEngine<br/>手写识别]
    C --> CE[CustomEngine<br/>用户词/联想/日期/常用语快捷码/表达式]
    D --> E[Rime JNI → libwhaleime.so]
    H --> E2[NCNN 手写原生库]
    D --> F[DictDecoder<br/>candidateState 快照]
    H --> F
    CE --> F
    F --> G[Compose 界面<br/>候选栏 / 候选面板 / 工具栏]
    G --> I[ImeService<br/>SmartSpacing / SentenceCase / commitText]
```

`candidateState` 的 `generation` 区分「整表替换」与「增量追加」，界面据此决定是否重置滚动位置。九键与 14 键的组合串是大写键码，`RimeEngine` 负责把它们还原成拼音展示，并在读音筛选/试打时写回引擎。

### 拼音纠错与模糊音的设计

> 开源社区没看到有特别成熟的汉语拼音拼音纠错方案（如果有请提醒一下，学习学习），当前的纠错方案搞了一个多月才完善。

纠错和模糊音：纠错从按错的键还原想打的音节；模糊音（z/zh、n/l、an/ang 等，以及 `j/q/x/y` 后的 v≈u）是同一读音的合法拼写，不算错误。两者都落在音节层——拼音输入就是把字母流切成音节、词表按音节 id 检索。音节表只有约四百条，不必对几十万词条做模糊匹配，一次按键的额外开销是毫秒级。


容错检索是音节表上的 BFS （广度优先搜索）。音节表本身就是一棵前缀树（prism），搜索状态是 `(前缀树节点, 已消费输入位置, 已用误按数)`，从 `(root, 0, 0)` 出发：

| 转移 | 含义 | 代价 |
| --- | --- | --- |
| 原样前进 | 按键与拼写一致 | 0 |
| 邻键替换 | 按到隔壁键（QWERTY 几何邻键含上下排斜向；14 键另有键码邻键表） | 1 |
| 插入字母 | 漏打：树多吃一个字母，输入指针不动（最多连补 2 个，须在同一位置） | 1 |
| 删除字母 | 多打：跳过输入字符，树不动 | 1 |
| 相邻换位 | 两个字母颠倒 | 2 |

BFS 的层数正好是误按次数，把所有 `≤ 阈值` 的路径走完就穷尽了「这个位置可能是什么音节」；树的深度只有音节长度（≤6），状态数几十到几百。逐个音节算编辑距离则要跑 400 次字符串 DP，还表达不了「一个音节吃掉不同长度的按键」。阈值取 2：移动端手误通常每个音节错一到两键，上游取 5 会让三字母的乱码也拼出音节，候选里全是垃圾。

枚举出的解释还要过三道闸门：长度比例落在 1/2~2 之间，拒掉「两个键解释成七个字母」；按「音节 + 跨度」去重，同一音节的不同跨度在图上是长度不同的边（`hoafe` 的 `hao` 既可由 `ho` 补一个 a 得到，也可由 `hoa` 换位得到），多音节纠错要靠长跨度那条拼出整句，同跨度只留误按最少的一份；配额每段每档 4 条、总计 6 条，优先「误按少 → 长度偏差小 → 覆盖按键多」，避免按音节 id 截断时丢掉关键音节（`lsishi` 里的 `lao`，laoshi <-> 老师）。

构图与排序。输入位置是顶点，命中的音节是从起点到终点的边，边上记拼写类型（全拼/简拼/补全/纠错）、是否改过键与误按数；按位置递增用优先队列取点，每条边都让位置严格增大，因此是一张有向无环图。若整串能被「原样 + 全拼」切完，更差的简拼边与补全边删掉，纠错边及其终点豁免（否则纠错只能出现在最后一个音节）。排序主键取**可信覆盖 = 解释到的字节数 − 误按键数**，不用覆盖长度：四音节全改过的长词同样满覆盖，按覆盖长度排会无条件压过精确候选。同分先比覆盖更远，再比词频与语法分，同一终点里原样候选先出。词条权重用同一把尺子：精确 0、简拼 `log(0.1)`、补全 `log(0.05)`、纠错每错一键 `log(0.01)`。整屏纠错候选限流 4 条（短输入放宽到 8），否则每个纠错音节带出的整片同音词会挤满候选并拖慢组句；多音节输入在图上束搜索组句，纠错边以惩罚参与打分。

候选的切分用 DFS (深度优先搜索)，最优值与路径数用记忆化 DP。每条候选的编码要回答「从哪走到哪、每个音节吃掉哪段输入（preedit 分隔符按这个打）、路径中有没有改过键」，都是存在性问题，一条见证路径就够，深度只有音节数（≤6），所以写成带路径栈的递归：压栈时记下这一段，走到终点即返回，走不通弹栈换边，分支按跨度从长到短，保证切分「音节能长则长」。判断「候选是否改过键」「是否存在多种精确切分」则要求最优值或路径数，必须在有向无环图上做：前者状态是 `(第几个音节, 输入位置)`，缓存该后缀「原样字节最多、误按最少」的结果，否则会沿不同前缀把同一后缀反复展开；后者按位置递增累加 `ways[end] += ways[pos]`（只走非纠错边，超过阈值即封顶）。上游另有一条按整词编辑距离建纠错索引的 DFS（枚举删字母后的变体），本项目未启用：它需要从词表源重建索引，而音节层搜索已覆盖同样的误按模型。

以输入 `hoafe` 想打「好的」为例，一次完整流程如下：

```mermaid
flowchart TB
    A["按键 h o a f e"] --> B["位置 0：查音节表前缀<br/>h ✓，ho ✓（hou 的前缀）<br/>hoa ✗ → 没有任何原样音节"]
    B --> C["容错 BFS（预算 2 键）"]
    C --> C1["① 在 h 后插入 a<br/>h → ha → 吃入 o → hao<br/>吃掉 2 个按键，误按 1"]
    C --> C2["② 交换 o / a 两个按键<br/>h → 吃入 ao → hao<br/>吃掉 3 个按键，误按 2"]
    C1 --> E1["边 0→2：hao，纠错边，代价 1"]
    C2 --> E2["边 0→3：hao，纠错边，代价 2"]
    E1 --> G["顶点 2 还有一条原样边 a → 3<br/>两条路在 3 汇合；剩余 fe 无原样音节"]
    E2 --> G
    G --> G1["容错 BFS：f→d 是邻键<br/>再原样吃 e → de<br/>吃掉 2 个按键，误按 1"]
    G1 --> E3["边 3→5：de，纠错边，代价 1"]
    E3 --> S["另一条 0→2→5 也满覆盖<br/>（de 需先删 a 再 f→d）<br/>两条路径音节序列都是 hao'de"]
    S --> Q["词表按音节 id 查 hao'de → 好的<br/>权重 = 词频 + 每键 log(0.01) 的纠错罚分 + 语法分"]
    Q --> R["排序键：可信覆盖 = 5 − 3 = 2<br/>低于任何原样满覆盖候选（cover 5），<br/>无更高 cover 的候选时排首位"]
    R --> T["comment = hao'de? → 右上角问号角标<br/>上屏；选了非首位候选才写入用户词库"]
```

### 键盘界面层（Compose）

- `ImeService` 返回缓存的单一 Compose 根视图 `ImeComposeRoot`：旋屏、切换输入框均复用同一份组合，仅在隐藏时把生命周期降到已创建状态，避免反复重建的开销。物理键盘模式下另有 `HardwareCandidateView`（`onCreateCandidatesView` 的 Compose 版本），候选跟随光标浮动，与软键盘自带候选栏互斥。
- `ImeController` 持有全部界面状态（设置页、符号/页码、剪贴板、常用语编辑、候选高亮、编辑键盘浮层等）与缓存失效计数器；`ImeApp` 负责渲染候选栏、单手/悬浮布局、工具栏、常用语弹层与各类容器（键区网格、候选面板、符号面板、剪贴板面板、手写会话等）。
- `KeyboardManager` 不持有任何视图，只暴露两个状态流：当前键盘类型（九宫格、14 键、全键、全键英文、数字、符号、设置、手写、候选、剪贴板、文本编辑、笔画）与缓存失效版本号。
- `KeyboardBuilder` 依据布局数据构建键帽对象并按布局掩码缓存，`InputModeSwitcher` 通过位掩码选择布局；`Environment`（单例）根据偏好与屏幕尺寸计算全部像素尺寸。
- `ThemeManager` 管理 23 款内置主题与自定义主题并通知监听者，主题变更通过键盘版本号失效刷新；自定义主题的背景图裁剪走 `compose/crop`，预览与键盘真实渲染同源。
- 改布局、尺寸、比例、单手或主题后的标准失效序列：`Environment.instance.initData()` + `KeyboardBuilder.instance.clearKeyboardMap()` + `KeyboardManager.instance.clearKeyboard()`；Compose 根还需要 `applyPreferredHeight()`。

### 偏好与持久化

- 偏好采用声明式封装：`AppPrefs` 只做装配与变更广播，设置分在 `Internal`（本机运行期状态，不导出）、`Input`、`KeyboardSetting`、`Feedback`、`Clipboard`、`Handwriting`、`Voice`、`Other` 等分类里，每个字段是带界面元数据的 `ManagedPreference`；设置界面同样由 Compose 按这份元数据渲染（`SettingsGroups` / `SettingsList`，导航为 `SettingsDest` + Compose `NavHost`），没有偏好片段与导航图资源，副作用集中在 `SettingsEffects.onChanged`。`ThemePrefs` 单独管理主题与设置页自身外观。
- Room 数据库 `ime_db`（版本 1，唯一基线；磁盘版本不匹配时重建表）存储侧边符号、剪贴板、常用符号、常用语、工具栏功能开关与用户词表。用户词典的统一读写入口是 `UserWordManager`，它在内存中维护两套索引（「录入时的编码 → 词」与「词本身的读音前缀 → 词」），避免按键路径查询数据库；常用语的快捷码索引由 `PhraseQuickCodeManager` 维护，增删改后需 `reload()`。
- 备份包格式为 zip v2：第一个 entry 是 `manifest.json`（格式版本 + 分类清单），设置项按偏好组拆分、词典/剪贴板/常用语/符号走 jsonl、主题与 `rime-user` 目录单独打包；导入前可只读 manifest 预览内容，支持覆盖与合并两种模式。自动备份固定导出「用户词典 + 学习词 + 剪贴板」三项，周期与 SAF 目录在设置中配置。
- Rime 用户数据（自学习词库 userdb、`*.custom.yaml`、部署产物）与共享词库目录（按版本号隔离的只读 `rime-v<N>`）彻底分离：升级词库即新建版本目录、清理旧版本目录，日常启动零拷贝。纠错/模糊音/v≈u 由 `CorrectionSchema` 写成 `pinyin.custom.yaml` 与 `t14_pinyin.custom.yaml` 补丁并按需重部署。
- 设置会话结束时会把偏好同步到设备加密存储；`Internal` 中的版本标记、剪贴板游标、自动备份目录等本机状态不进入备份包。

## 二次开发指南

### 环境要求

- JDK 21，Android SDK（`compileSdk 36`，`minSdk 33`）；SDK 路径写在自己的 `local.properties`（模板见 [`local.properties.example`](local.properties.example)），或用环境变量 `ANDROID_SDK_ROOT` / `ANDROID_HOME` 指定
- 重建原生引擎需要 NDK 28.0.13004108 与 CMake 3.31.6，并使用 pwsh 7+ 运行 `scripts/build-engine.ps1`；完整流程与踩坑记录见 [`ime-native/README.md`](ime-native/README.md) 与 [`ime-native/native/README.md`](ime-native/native/README.md)

### 常用命令

```sh
./gradlew :app:assembleDebug             # 构建调试 APK
./gradlew :app:assembleRelease           # 构建压缩/签名发布 APK
./gradlew :app:installDebug              # 安装并启动到设备
./gradlew clean
```

```powershell
pwsh -File scripts/deploy-apk.ps1                  # 编最新 debug 并安装到已连接设备；无设备时自动拉起模拟器
pwsh -File scripts/start-emulator.ps1 -InstallApk -EnableIme
pwsh -File scripts/build-release.ps1 -Clean -Install   # 签名检查 + 打包 + apksigner 验签（可 -OutDir）
pwsh -File scripts/build-engine.ps1 -FetchSources  # 首次：拉引擎源码并编依赖（约 6 个源码包）
pwsh -File scripts/build-engine.ps1 -SkipDeps      # 只重编 JNI 层，约 20 秒/ABI
pwsh -File scripts/precompile-dict.ps1             # 在模拟器上重编 Rime 词库（默认含 23 个细胞词库）
pwsh -File scripts/verify-emoji.ps1                # 校验表情/符号数据与随包字体的字形覆盖
pwsh -File scripts/split-core-res.ps1              # 按引用裁剪 :ime-core 的 res 副本
```

说明：

- 无产品风味，构建类型为 `debug`/`release`，任务名即 `assembleDebug` / `assembleRelease`。
- `versionCode`/`versionName` 按打包时刻自动生成，无需手工维护：`versionCode` 是 2026-01-01 00:00（GMT+8）起的分钟数（严格递增），`versionName` 是 `yyMMdd.HHmm`，APK 文件名为 `XiaoBaiLongIME_<yyMMddHHmm>_<buildType>.apk`。
- 发布签名读取自 `keystore/keystore.properties`（已 gitignore）或 `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD` 四个环境变量；`debug` 构建同样使用发布签名配置，缺少签名文件时 Gradle **不报错**、直接产出未签名包，打包前建议用 `scripts/build-release.ps1`（会先拦截）。
- `assembleRelease` 不跑 `lintVital`（`checkReleaseBuilds = false`），需要检查时手动执行 `./gradlew :app:lintRelease`。
- ABI：只支持 64 位，`arm64-v8a`（真机/发布）与 `x86_64`（模拟器原生加载验证）；32 位已移除。`scripts/build-engine.ps1` 一次编出两个库，固定先 `x86_64` 后 `arm64-v8a`。debug/release 包都带 `x86_64` 的 `libwhaleime.so`，但手写 `libhccr_jni.so` 默认只编 `arm64-v8a`（ncnn 的 x86_64 预编译库未入库，仅当本地存在时才加编），因此干净 clone 的模拟器上手写入口不可用，拼音引擎验证不受影响。
- 遇到「能构建但运行异常」的问题时，先看 [`ime-native/README.md`](ime-native/README.md) 与 [`ime-native/native/README.md`](ime-native/native/README.md)（原生引擎架构、构建流程与踩坑记录）；构建参数一律以根 `build.gradle` 与各模块 `build.gradle` 为准。

### 扩展指引

- **新增设置项**：在对应分类文件（`preference/InputPrefs.kt`、`preference/KeyboardPrefs.kt`、`theme/ThemePrefs.kt` 等）声明 `ManagedPreference`（数据 + UI 元数据），设置界面与搜索索引会自动收录；若该项会影响键盘或引擎，同时把 key 登记到 `SettingsEffects` 的相应集合，否则改完设置不会立即生效。仅当需要自定义界面时才在 `compose/settings/screens/` 下新增页面，并在 `SettingsDest` 里注册 route（只增不改名）。
- **新增输入方案**：方案 ID 是 `config/SchemaIds` 里的字符串常量，激活方案持久化在 `AppPrefs.internal.pinyinModeRime`，由 `InputDispatcher.initImeSchema` 应用；同时补 `InputModeSwitcher` 的布局位掩码、`KeyboardManager.KeyboardType`、`KeyboardData` 的键位表与界面入口。
- **14 键类「键码方案」**：键位表 `KeyboardData.layoutT14Cn`、`T14KeyMap.CHAR_TO_KEY`（由 `ime-native/native/scripts/gen-t14-algebra.py` 生成）与 `t14_pinyin.schema.yaml` 的 derive 段必须三处同步；每个方案还需独立 prism（14 键是 `t14_pinyin.prism.bin`，与九键共用 `pinyin.table.bin`），由 `scripts/precompile-dict.ps1` 编出。
- **新增候选来源**：仿照 `CustomEngine`（用户词、联想、日期时间快捷、常用语快捷码、表达式计算）接入 `DictDecoder` 管线，保持「界面只经 `KeyDispatcher`/`InputDispatcher` 触达引擎」的分层约束。
- **新增键盘布局**：扩展 `KeyboardManager.KeyboardType` 与 `KeyboardData`，布局选择交给 `InputModeSwitcher` 的位掩码，界面容器在 `compose/keyboard/` 下实现。
- **数据库变更**：修改 `ime_db` 实体时，在 `storage/migration/Migrations.kt` 新增 `Migration` 并追加到 `ALL`，同时提升 `ImeDatabase` 的 `@Database(version = ...)`；注意数据库以 `allowMainThreadQueries()` 构建，且版本不匹配时会重建表。
- **用户词典与常用语**：用户词所有写入必须经 `UserWordManager`，以保证内存索引同步；常用语变更后调用 `PhraseQuickCodeManager.reload()`。导入导出不单独实现，统一走「设置 - 备份与恢复」的 zip 包。
- **备份分类**：新增分类要同时改 `BackupCategory`（id 与默认勾选）、`UserDataBackup` 的导出/导入分支、备份页勾选项；偏好分类的类名就是备份分组 id，不要改名。
- **主题**：内置主题在 `ThemePreset` 声明后加入 `ThemeManager.BuiltinThemes`（顺序即设置页展示顺序）；自定义主题的读写统一走 `ThemeFilesManager` / `CustomThemeSerializer`。
- **词库/方案资产变更**：必须递增 `config/DictDataVersion.kt` 里的 `CURRENT_RIME_DICT_DATA_VERSIOM`，否则已安装设备不会重新复制词典；引擎与词库的演进历史也记录在该文件的注释里，改动前请先阅读。中文主词库默认含细胞词库（`pinyin.table.bin` 约 59.6 MB），可用 `precompile-dict.ps1 -WithCells:$false` 或 `-CellOnly` 裁剪。
- **原生引擎改动**：改 `ime-native/native/src/**` 后用 `scripts/build-engine.ps1 -SkipDeps` 重编两个 ABI；`com.whale.ime.rime` 与 `com.whale.ime.handwriting` 的包名/符号是原生库 ABI，不能单方面重命名。

本项目不包含单元/自动化测试，验证方式为构建后于真机或模拟器实际运行。

## 许可证与上游致谢

小白龙输入法基于 WhaleIME v1.0.1 的输入引擎和基础界面开发。仓库内的界面示例来自这一上游版本。 [示例截图](images/) · [WhaleIME v1.0.1](https://github.com/charent/WhaleIME/releases/tag/v1.0.1)

小白龙项目贡献者有权许可的原创代码采用 MIT 许可证。上游代码、依赖、数据、模型与图像按各自的授权条款使用和分发。 [项目 MIT 许可证](LICENSE) · [第三方开源声明、引用链接和许可正文](THIRD_PARTY_NOTICES.md)

感谢输入法和开源社区的贡献。 [RIME 中州韵](https://rime.im/) · [同文输入法](https://github.com/osfans/trime) · [语燕输入法](https://github.com/gurecn/YuyanIme) · [小企鹅输入法](https://github.com/fcitx5-android/fcitx5-android)
