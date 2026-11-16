# 技术决策：音频还原优先

日期：2026-11-17。状态：初始方案，尚未实现或实测。

## 新建还是 fork

选择新建独立仓库，复用组件。fork 并不会自动改善解码精度或绕过 Android 输出限制；目前也没有足够证据认定某个候选项目适用于所有手机和输出设备。

| 候选 | 查得的项目方向 | 当前取舍 |
| --- | --- | --- |
| Auxio | Media3 本地播放、无缝播放、ReplayGain；仓库标示 GPL-3.0 | 可参考播放器结构，没有据此证明 USB 原样输出 |
| Gramophone | Media3 原生播放器；仓库标示 GPL-3.0 | 可参考系统集成；不因 UI 或功能完整就整仓继承 |
| Flick | Flutter + Rust，项目声称支持独立 UAC2 USB 输出；仓库标示 MIT | 候选研究对象；尚未审计其转换、驱动与数据一致性 |
| decent-player | 项目提供 USB 驱动和 Media3 集成，独立播放器仍在路线图中 | 可研究可拆分组件；尚未完成许可证文件和硬件兼容性审查 |

上述是公开资料初筛，不是源码审计、法律意见或质量认证。没有复制候选项目代码。

## 分层

1. 文件与元数据：解析容器和轨道参数，保留未知值，不把文件标签当成实际输出。
2. 解码：输出 PCM，记录 sample rate、channel layout、encoding 和有效位深。
3. 可选处理：原声模式旁路 DSP；不插入隐式增益或变速处理。
4. 输出：系统 AudioTrack 和支持的官方 USB bit-perfect 路径分别管理。独立 USB 驱动保持隔离。
5. 诊断：记录文件格式、解码结果、应用提交格式、当前路由、系统能力、API 请求结果、已知处理和测量证据。

## 精度约束

不得把高位深音频静默压到 16 bit。不能用“开启 float 输出”替代精度分析：float32 可以精确表示适当归一化的 16/24 bit 整数 PCM，但不能精确容纳所有 32 bit 整数 PCM 值。扩位时允许不损失有效信息的零填充，并记录表示变化；未经解释不能直接比较不同位宽的原始字节。

不为宣传统一升频到 192 kHz。不把 AAudio、独占、offload、direct playback 或 DAC 显示的采样率单独作为逐位一致的证明。

Media3 的具体稳定版本、默认精度、可用 decoder 和 sink 行为在实现时从官方文档与源码核实并锁定，不能假定默认配置满足全部目标。

## 系统边界

官方 USB bit-perfect API 从 Android 14 起提供，但相关行为是设备可选支持。必须查询能力、检查调用结果并观察路由变化。拔插、音频焦点和系统通知可能让链路变化，需重新评估状态。

蓝牙由系统和耳机协商传输格式，不能承诺源 PCM 原样送达。手机内置 DAC 的实际处理也需要设备证据。

严格模式若无法建立所需路径，应暂停并解释原因；普通模式可使用系统路径，但状态必须明确。

bit-perfect 模式通常依靠硬件音量控制；切换路径不得自动把设备音量推到最大。音量、插拔和焦点变化的行为需要实机验证。

## 参考资料

- https://developer.android.com/media/platform/improve-audio-playback
- https://source.android.com/docs/core/audio/preferred-mixer-attr
- https://developer.android.com/reference/androidx/media3/exoplayer/audio/DefaultAudioSink.Builder
- https://www.xiph.org/flac/features.html
- https://github.com/OxygenCobalt/Auxio
- https://github.com/FoedusProgramme/Gramophone
- https://github.com/moss-apps/Flick
- https://github.com/Ma145/decent-player
