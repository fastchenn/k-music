# K Music

一款以可验证的音频忠实还原为首要目标的 Android 本地音乐播放器。

## 当前状态

0.1 音频原型：已实现本地选曲、播放/暂停、进度跳转、后台媒体会话、音频链路诊断和官方 libFLAC 扩展。每首文件的解码和输出配置单独校验。尚未完成实体手机/USB DAC 的端到端验证。

仓库：[fastchenn/k-music](https://github.com/fastchenn/k-music)；应用显示名称：K Music；当前可见性：私有。

## 首要目标

- 正确解码本地无损音频，保留源采样数据、声道关系和有效精度。
- 默认关闭 EQ、ReplayGain、响度统一、淡入淡出、交叉淡化、空间音效及变速。
- 应用增益为 1.0；硬件不支持原始格式时明确报告限制，避免无提示降级。
- 在设备支持并经过验证的 USB 路径上实现 bit-perfect；普通系统输出和蓝牙不承诺端到端 bit-perfect。
- 保留正常的音频焦点和暂停行为。收到需要降低音量的焦点事件时优先暂停，避免为了保持增益而压过通话。
- 界面暂时仅满足选文件、播放、暂停、跳转和查看输出状态。

“无损解码”“按原采样率配置”“系统声明 bit-perfect”和“已测得输出采样一致”是不同的结论，分别记录。

## 技术方向

新建独立工程，使用成熟的解码与播放组件。采用 Kotlin + AndroidX Media3 1.11.1，以及其官方 FLAC 扩展（libFLAC 1.5.0），审查并扩展 AudioSink。必要时引入经审核的原生组件，不自行重写成熟音频编解码器。

USB 优先评估 Android 14+ 官方 AudioMixerAttributes BIT_PERFECT 路径。独立用户态 USB 驱动作为后续独立验证项目，不能仅凭 README 宣传直接认定可靠。

架构和验收要求见 [技术决策](docs/architecture.md)、[验收标准](docs/verification.md) 与 [路线图](docs/roadmap.md)。

## 开源与依赖

尚未选择本项目许可证，也未复制第三方项目代码。选择具体依赖或复用代码前检查其实际许可证、传递依赖与必要的声明。

## 运行与构建

需要 Android 8.0+；当前首版支持 RIFF/WAV 整数 PCM 与原生 FLAC，16/24 bit，1–2 声道，8–192 kHz。只通过系统文件选择器读取用户授权的文件，不需要全盘文件权限、网络权限或 root。

使用 Android Studio 或 JDK 17 + Android SDK 36：

```sh
python3 tools/prepare_native.py
python3 tools/generate_fixtures.py  # 需要 FFmpeg，仅生成测试素材
./gradlew testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
# 有连接的设备/模拟器时执行：
./gradlew connectedDebugAndroidTest
```

首次构建会安装 NDK 27.2.12479018 与 CMake 3.22.1。APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。GitHub Actions 同时构建并执行原生解码精度测试，产物名 `k-music-debug`。

## 本版音频边界

- FLAC 使用官方原生扩展；24 bit 整数经 Media3 float32 表示输出，16 bit 保持 PCM16。不开启 EQ、ReplayGain、HAGC、跳过静音或 offload。
- 构建时关闭 Media3 1.11.1 内置的 20 毫秒起播渐强，保持 PCM 从首个样本起的原始幅度。
- 对超出本版范围的格式明确报错。在音频写入 AudioTrack 之前核对位深、采样率和声道，配置不匹配时停止播放。
- 音频焦点丢失时暂停，不主动用软件衰减继续播放；拔出耳机时暂停。
- 诊断区分别展示文件元数据、送入 sink 的 PCM 和 AudioTrack 提交配置。已连接输出设备列表不等于实际活动路由。
- Android 14+ 查询 USB bit-perfect 能力；本版**尚未启用**官方 bit-perfect 输出，也未集成独立 USB 驱动。普通播放不能保证系统混音之后仍然逐位一致。
- Android 模拟器测试逐样本比较 WAV / FLAC 的参考 PCM 与交给 AudioTrack 的缓冲区。当前没有物理数字输出测量结果。
- 首版每次打开一首文件；音乐库、播放列表、无缝切歌和视觉设计留待后续。

第三方源代码与版权说明见 [third_party](third_party/README.md)。
