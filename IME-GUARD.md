# IME Guard 技术方案与测试计划

## 现有工程与改版理由

`:app` 声明桌面入口、系统输入法服务、DS 设置和守护组件。系统通过 `android.permission.BIND_INPUT_METHOD` 绑定 `ImeService`，并从 `app/src/main/res/xml/method.xml` 读取输入法元数据。应用面向 Android 13 及以上，目标 API 为 36。

`:ime-ui` 的 `ImeService` 持有 Compose 键盘及输入法控制器。输入分派、候选、用户词库和 Rime 调用位于 `:ime-core`。原生引擎载荷位于 `:ime-native`。其他 UI 功能包含 DS 面板、图片和文件选择，以及本地会话。

默认输入法由前台服务监测。系统没有可靠公开信号来区分用户主动切换和系统切换，因此普通守护记录「变化原因未知」，由用户确认恢复。防抢占锁定可以通过内置无线 ADB 或既有的 Shizuku 授权恢复本输入法。想主动换键盘时，可在守护通知暂停锁定，或从守护页打开系统输入法设置以同时暂停锁定。

## 模块结构

| 文件或路径 | 职责 |
| --- | --- |
| `ime-ui/.../ui/guard/ImeGuard.kt` | 读取当前输入法、启用列表、通知能力及模式开关。管理有上限的本机事件记录。 |
| `ime-ui/.../ui/guard/ImeGuardDiagnostics.kt` | 接收生命周期样本。读取本进程退出类别并生成脱敏报告。 |
| `ime-ui/.../ui/guard/ImeGuardService.kt` | 用户授权的后台监测。合并重复切换事件，管理提醒和停止操作。 |
| `ime-ui/.../ui/guard/ImeGuardBootReceiver.kt` | 在后台监测和开机恢复均开启时恢复服务。 |
| `ime-ui/.../ui/guard/ImeGuardShizuku.kt` | 对接官方授权，查询 Binder 连接，并按需短时绑定恢复服务。 |
| `ime-ui/.../ui/guard/ImeGuardShellService.kt` | 只接受本应用 UID 调用，向同一 Android 用户执行固定的输入法恢复命令。 |
| `ime-ui/.../ui/guard/adb/` | 本机无线 ADB 配对、设备身份存储、连接状态和短时配对通知。复用 Shizuku 的配对算法。 |
| `ime-ui/.../compose/settings/screens/AdbAccessScreen.kt` | 系统设置引导、配对与重连、撤销授权、守护与键盘模式设置。 |
| `ime-ui/.../compose/settings/screens/ImeGuardScreen.kt` | 模式管理、状态展示、系统恢复入口和报告导出。 |
| `scripts/ime-guard-diagnostics.ps1` | 默认诊断，显式指定操作时可用 ADB 恢复本输入法。 |

生命周期接入只增加 `ImeService` 的观察通知。兼容 DS 与宿主各自的连接逻辑时，诊断使用 `super.getCurrentInputConnection() != null` 判断宿主连接对象是否存在。诊断层不保存连接对象，不发探测请求，不读选区、包名、`EditorInfo` 或文本。窗口收起与输入会话结束是两种状态，硬件键盘也可以有活动会话。

## 权限和模式

| 模式 | 启用方式 | 权限与降级 |
| --- | --- | --- |
| Standard | 设置页面按需查看。生命周期记录另有开关，默认关闭。 | 使用公开的输入法和进程状态 API，无新增运行时权限。无法读取时显示未知。 |
| Authorized | 单独开启后台监测。开机恢复需另行开启。 | 使用前台服务。Android 13 及以上用 `POST_NOTIFICATIONS` 控制提醒，Android 14 及以上声明 `specialUse`。通知被拒绝时仅保留监测和本机事件。 |
| 内置无线 ADB | 在系统开发者选项开启无线调试，用六位系统配对码完成授权。 | 连接限于本机回环地址。守护只以 shell 身份检查连接，以及在对应开关开启时用 `ime set` 或 `ime enable` 操作本应用的输入法。应用本身无需 `WRITE_SECURE_SETTINGS`。 |
| Shizuku | 已安装管理器的用户可继续使用原有授权。 | 要求 Shizuku 13 及以上和用户授权，操作范围同上。内置方式配对后优先使用内置连接。 |

授权模式关闭后会停止服务、注销系统监听、关闭开机接收入口并清除通知。系统通知授权可在系统设置撤销。输入法内的配对、连接和撤销使用「高级权限 / ADB 授权」。已有的 Shizuku 授权可在其管理器内撤销。上一版已开启的后台或开机设置会保留。

新版只持久化最多 32 条时间和事件枚举。进程退出诊断只读取本应用同一进程的近期退出时间和原因码。报告中的默认键盘用本应用、其他或未知表示，启用列表只导出数量。导出由用户主动复制到剪贴板。

## 状态机与边界

- 会话状态来自服务创建、开始输入、输入结束、窗口显示或隐藏、服务销毁。连接存在只能证明系统提供了对象，远端编辑器可能随后断开。
- 后台状态为关闭、启动中、运行中、受限或停止。系统强行停止时，服务可以中断，设置页会根据实际运行状态显示可重新启动。
- 可读到默认键盘时才计算变化。重复通知按选中的组件去重。从本应用切走时提供提醒和系统选择器入口。原生 API 无法可靠判断切换的意图，也无法绕过应用自带的安全键盘。
- 锁定开关开启后才自动切回。每次将要执行恢复时再次校验开关与输入法状态。30 秒内三次尝试后，如继续出现反复切换则暂停锁定。后台守护关闭时也关闭锁定。
- 无线配对成功后，用 Android Keystore 持有的密钥加密保存配对身份。重新连接从系统发布的服务发现端口，端口发现失败时可手动填写。关闭无线调试会失去连接，系统配对记录仍有效时可重新连接。应用内撤销会暂停锁定并删除本机身份，系统配对条目可在无线调试设置中移除。
- `adbd` 由 Android 的无线调试开关启动。配对后的 shell 连接按需打开，并在命令结束后关闭。持续监控由既有守护服务负责，数字配对通知有最长两分钟的单独运行期限。
- Android 13 读取 `Settings.Secure.DEFAULT_INPUT_METHOD`。Android 14 及以上优先使用 `getCurrentInputMethodInfo()`，无法查询时尝试系统设置。进程退出历史 API 自 Android 11 可用，但历史条目有限。系统和厂商后台策略可能影响开机恢复。
- 设置中的配对入口使用应用内无线 ADB，配对身份仅用于本输入法。首次配对时需要从 Android 系统设置获取六位配对码。守护诊断只显示已经可用的 Shizuku 兼容授权。

## 验证计划

| 场景 | 真机预期 |
| --- | --- |
| Android 13 与 Android 14–16 | 当前默认和启用列表可读或明确显示未知。可打开系统选择器。 |
| 三个开关均关闭 | 无诊断记录、守护前台服务和开机恢复；拼音、候选、物理键盘、DS 聊天、选图和选文件照常。 |
| 输入会话、窗口、密码和安全键盘 | 只记录状态。切换文本框、收起键盘或返回时不用读取文本。密码和安全键盘遵循原有系统路径。 |
| 手动切到其他键盘、多次切换和切回 | 普通守护只提醒。开启锁定时尝试切回，暂停后再次切换应成功。 |
| 禁止通知、后台受限、重启及强行停止 | 能力降级显示清楚。守护开启时才启动服务。开机接收器默认禁用。 |
| 进程崩溃、系统回收或权限变更 | 系统有记录时报告退出原因。无记录时显示无记录或不可读，不推断攻击。 |
| Shizuku 已启动、未授权、授权、撤销、停止 | 管理器能识别客户端。只有授权且锁定开启才能恢复，撤销后降级。 |
| 未安装 Shizuku，首次配对、输错码、再次连接 | 正确的六位码可配对，错误码显示失败。配对端口与连接端口可分别手动输入。 |
| 关闭无线调试、重新开启、撤销配对 | 连接失效后基础输入照常。配对保留时可重连。撤销应用内授权后停止自动切回。 |
| 设置与键盘菜单 | 两处自动切回使用同一开关。悬浮键盘按横竖屏分别保存，单手键盘选项同样同步。 |

电脑端运行 `pwsh -File scripts/ime-guard-diagnostics.ps1` 默认只读取诊断。追加 `-Action Restore` 切回本输入法，或用 `-Action EnableAndRestore` 同时启用。可用 `-WhatIf` 预览。多设备用 `-Serial` 指定，工作资料可指定 `-AndroidUser`。

参考 [InputMethodService](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)、[InputMethodManager](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager)、[ApplicationExitInfo](https://developer.android.com/reference/android/app/ApplicationExitInfo)、[ADB](https://developer.android.com/tools/adb) 和 [Shizuku 官方 SDK](https://github.com/RikkaApps/Shizuku-API)。
