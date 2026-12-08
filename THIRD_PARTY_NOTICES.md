# 第三方开源声明与上游引用

根目录 MIT 许可证适用于小白龙项目贡献者有权许可的原创代码。第三方组件和资源适用各自的许可。源文件已有的版权、许可和变更说明继续适用。 [项目 MIT 许可证](LICENSE)

## 上游工程与输入引擎

| 组件及用途 | 许可证正文 | 上游来源 |
| --- | --- | --- |
| WhaleIME v1.0.1，基础输入法代码、界面以及 `images/` 中的 11 张上游示例图 | [MIT](LICENSES/WhaleIME-MIT.txt) | [WhaleIME v1.0.1](https://github.com/charent/WhaleIME/tree/v1.0.1) |
| librime 1.17.0，RIME 拼音引擎 | [BSD-3-Clause](LICENSES/librime-BSD-3-Clause.txt) | [librime 1.17.0](https://github.com/rime/librime/releases/tag/1.17.0) |
| librime-octagram，八股文语法插件 | [BSD-3-Clause](LICENSES/librime-octagram-BSD-3-Clause.txt) | [librime-octagram](https://github.com/lotem/librime-octagram) |
| yaml-cpp 0.8.0，YAML 解析 | [MIT](LICENSES/yaml-cpp-MIT.txt) | [yaml-cpp 0.8.0](https://github.com/jbeder/yaml-cpp/tree/0.8.0) |
| LevelDB 1.23，引擎存储 | [BSD-3-Clause](LICENSES/leveldb-BSD-3-Clause.txt) | [LevelDB 1.23](https://github.com/google/leveldb/tree/1.23) |
| OpenCC 1.1.9，简繁转换 | [Apache-2.0](LICENSES/OpenCC-Apache-2.0.txt) | [OpenCC 1.1.9](https://github.com/BYVoid/OpenCC/tree/ver.1.1.9) |
| marisa-trie 0.3.1，压缩字典索引 | [上游双许可正文](LICENSES/marisa-trie-COPYING.md)，本文引用其 BSD-2-Clause 条款 | [marisa-trie 0.3.1](https://github.com/s-yata/marisa-trie/tree/v0.3.1) |
| Boost 1.86.0，原生引擎依赖 | [BSL-1.0](LICENSES/Boost-BSL-1.0.txt) | [Boost 1.86.0](https://www.boost.org/releases/1.86.0/) |
| ncnn 20250503，手写推理，仓库内含其 Android 原生库与头文件 | [BSD-3-Clause 及上游随附声明](LICENSES/ncnn-LICENSE.txt) | [ncnn 20250503](https://github.com/Tencent/ncnn/releases/tag/20250503) |
| glslang 15.1.0，ncnn Android 分发内的头文件和静态库 | [上游许可合集](LICENSES/glslang-LICENSE.txt) | [glslang 15.1.0](https://github.com/KhronosGroup/glslang/tree/15.1.0) |
| Ismantic/Handwritten，手写识别项目 | [上游 Apache-2.0](LICENSES/Handwritten-Apache-2.0.txt) | [Handwritten](https://github.com/Ismantic/Handwritten) |

## 项目内的改编代码、数据与 Android 依赖

| 组件及用途 | 许可证及对应文件 | 上游来源 |
| --- | --- | --- |
| pinyin4j 本地修改版，简拼和多音字 | [GPL-2.0 正文](LICENSES/GPL-2.0.txt)，部分沿用源文件声明为 GPL-2.0-or-later。保留现有文件头，修改说明见 [pinyin4j package-info.java](ime-vendor/src/main/java/com/whale/ime/vendor/pinyin4j/package-info.java) | [pinyin4j](https://sourceforge.net/projects/pinyin4j/) |
| 白霜拼音与雾凇拼音，词库与输入方案 | [GPL-3.0 正文](LICENSES/GPL-3.0.txt)。对应输入数据及编译步骤仍待补齐 | [白霜拼音许可证](https://github.com/gaboolic/rime-frost/blob/master/LICENSE) · [雾凇拼音许可证](https://github.com/iDvel/rime-ice/blob/main/LICENSE) |
| EvalEx，本地 Kotlin 表达式求值器的上游 | 旧版 `com.udojava` 发布元数据为 MIT，新版 `com.ezylang` 使用 Apache-2.0。实际转写自哪个版本仍待核实 | [旧版 Maven 元数据](https://central.sonatype.com/artifact/com.udojava/EvalEx/2.7) · [上游迁移说明](https://ezylang.github.io/EvalEx/concepts/changes.html) |
| OpenPhoneUse，手机 Agent 的上游项目 | [MIT 声明](ime-ui/src/main/assets/licenses/openphoneuse.txt)，原署名为 joungminsung | [OpenPhoneUse](https://github.com/joungminsung/OpenPhoneUse) |
| Shizuku 和 Shizuku API 13.1.5，本机无线调试相关组件 | [改编说明及随包通知](ime-ui/src/main/assets/licenses/wireless-adb/NOTICE.txt) · [Shizuku Apache-2.0](ime-ui/src/main/assets/licenses/wireless-adb/Shizuku-Apache-2.0.txt) · [Shizuku API MIT](ime-ui/src/main/assets/licenses/wireless-adb/Shizuku-API-MIT.txt) | [Shizuku 引用版本](https://github.com/RikkaApps/Shizuku/tree/b844bc491f1790c72328e1a8e5b2349f8978f0ea) · [Shizuku API](https://github.com/RikkaApps/Shizuku-API) |
| BoringSSL 20250114、Conscrypt 2.5.3、Bouncy Castle 1.81，加密依赖 | [BoringSSL 许可](ime-ui/src/main/assets/licenses/wireless-adb/BoringSSL-LICENSE.txt) · [Conscrypt Apache-2.0](ime-ui/src/main/assets/licenses/wireless-adb/Conscrypt-LICENSE.txt) · [Conscrypt NOTICE](ime-ui/src/main/assets/licenses/wireless-adb/Conscrypt-NOTICE.txt) · [Bouncy Castle 许可](ime-ui/src/main/assets/licenses/wireless-adb/Bouncy-Castle-LICENSE.txt) | [BoringSSL](https://boringssl.googlesource.com/boringssl/) · [Conscrypt](https://github.com/google/conscrypt) · [Bouncy Castle](https://github.com/bcgit/bc-java) |
| RaTeX Android 0.1.15 与 KaTeX 字体，数学渲染 | [RaTeX MIT](ime-ui/src/main/assets/licenses/ratex/LICENSE.txt) · [字体 OFL-1.1](ime-ui/src/main/assets/licenses/ratex/KaTeX-OFL.txt) | [RaTeX](https://github.com/erweixin/RaTeX) · [KaTeX](https://github.com/KaTeX/KaTeX) |
| AndroidX、Jetpack Compose、Room、Emoji2、Kotlin 与 KotlinX 运行时、OkHttp | Apache-2.0。直接依赖和版本见 [ime-core/build.gradle](ime-core/build.gradle)、[ime-ui/build.gradle](ime-ui/build.gradle) | [AndroidX](https://github.com/androidx/androidx) · [Kotlin](https://github.com/JetBrains/kotlin) · [Kotlin 协程](https://github.com/Kotlin/kotlinx.coroutines) · [Kotlin 序列化](https://github.com/Kotlin/kotlinx.serialization) · [OkHttp](https://github.com/square/okhttp) |
| commonmark-java 0.24.0 及扩展，Markdown 渲染 | [BSD-2-Clause](LICENSES/commonmark-java-BSD-2-Clause.txt) | [commonmark-java 0.24.0](https://github.com/commonmark/commonmark-java/tree/commonmark-parent-0.24.0) |
| Noto Color Emoji 2.057，随包文件 `NotoColorEmojiCompat.ttf` | [OFL-1.1](LICENSES/NotoColorEmoji-OFL-1.1.txt)。字体内嵌版权为 Google Inc.（2022），许可标记为 OFL-1.1。文件与 WhaleIME v1.0.1 随包字体一致 | [Noto Emoji 字体许可](https://github.com/googlefonts/noto-emoji/blob/main/2D/fonts/LICENSE) |

## 仍待确认的资源

| 文件或组件 | 发行前待确认事项 |
| --- | --- |
| `ime-native/src/main/assets/rime/build/`、`rime/opencc/` 和 `pinyindb/` | 核对各词库和数据表的上游版本及独立许可，包括细胞词库、繁简和表情转换表以及 pinyin4j 数据表。为适用的预编译数据准备源数据和生成材料。 [词库编译脚本](scripts/precompile-dict.ps1) |
| `ime-native/src/main/assets/rime/zh-hans.gram` | 文件与 WhaleIME v1.0.1 随包模型一致。需从实际使用的 `lm_sc.arpa` 追溯作者、来源、许可和生成步骤。此前记录的 CC-BY-4.0 尚无该制品的出处支持。 |
| 表情和颜文字数据 | 核对引用数据的具体版本和各自的许可。 [Unicode 表情数据](https://unicode.org/emoji/charts/full-emoji-list.html) · [coddy.tech 颜文字参考](https://coddy.tech/tools/zh/kaomoji) |
| `ime-native/src/main/assets/hccr/` 与 `ime-native/third_party/ncnn-android/` | 手写模型的 `.bin` 与 `.param` 文件与 WhaleIME v1.0.1 对应文件一致，仍需确认与 Handwritten 上游制品的关系。核对各静态库的额外声明。 |
| `ime-ui/src/main/java/com/whale/ime/compose/tools/playground/GameCore.kt` 及小游戏相关素材 | 确认附件源码及相关素材的版权人和再分发许可。 |
| `ime-ui/src/main/res/drawable-nodpi/app_icon_art.png` | 确认蓝边图标的版权人及对外发布授权。 |

正式分发 APK 时，以实际构建产物为准补齐直接依赖和传递依赖的随包声明，并根据适用许可证交付相应源码与构建材料。

## 功能参考

- 内置浏览器与笔记的设计参考。 [Fulguris](https://github.com/Slion/Fulguris) · [Markleaf](https://github.com/jeiel85/markleaf-android) · [Markor](https://github.com/gsantner/markor) · [Notally](https://github.com/OmGodse/Notally)
- 联网接口示例与文档。 [DeepSeek 官方 chat-demo](https://github.com/deepseek-ai/chat-demo) · [DeepSeek API](https://api-docs.deepseek.com/) · [豆包实时流式语音识别 2.0](https://docs.volcengine.com/docs/doubao-voice/bidirectional-streaming-automatic-speech-recognition-websocket?lang=zh)
