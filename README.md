# 灵月语音输入法

完全离线的安全输入法：**不记录、不上传、不偷窥**。语音识别在本机完成，代码开源，谁都能审计。

![主界面](https://api.hls.gt.tc/voiceime/docs/main.png)
![拼音键盘](https://api.hls.gt.tc/voiceime/docs/pinyin.png)
![语音键盘](https://api.hls.gt.tc/voiceime/docs/voice.png)

## 为什么安全

- **完全离线识别**：内置 TinyASR 中文模型（约 34MB），按住话筒说话，本地转写上字，不走云端
- **不记录数据**：不保存输入内容、不存剪贴板历史（只读当前一条）、录音文件转写后即删、缓存自动清理
- **无统计无广告**：没有埋点、没有广告 SDK、没有后门
- **网络只做两件事**：检查在线更新、（瘦身版）下载语音模型。仅 HTTPS，关明文流量
- **密码框禁语音**：密码输入框自动切打字，语音不可用
- **权限最小化**：录音（语音输入）、网络（更新/模型）、前台服务（录音保活）、通知（切换入口）、安装更新、开机恢复通知——逐项有用途，无多余权限

## 功能

- 🎤 语音输入：按住说话松开上字，可选预览编辑再上字
- ⌨️ 拼音键盘：标准布局，整句连打多候选（音节切分+词频排序）、简拼（nh→你好）、错拼纠正、模糊音可选，约 2.8 万词库
- ⌫ 删除键：长按加速连删、左滑删词；模式往返状态保持（拼音组合不丢）
- EN 英文键盘、符号面板、表情面板、剪贴板（当前一条）
- 🔵 蓝色二次元主题，浅/深跟随系统，灵月头像图标
- ⇄ 切换不迷路：下拉磁贴 + 常驻通知 + APP 大按钮，任何键盘都能切回来
- ⏎ 回车智能：搜索框变搜索、发送框变发送，多行才换行
- 🔄 在线更新：APP 内检查更新

## 下载

- 完整版（模型内置，约 41MB）：https://api.hls.gt.tc/voiceime/voice-ime-full.apk
- 瘦身版（首次下载模型，约 3.7MB）：https://api.hls.gt.tc/voiceime/voice-ime.apk

> 0.4.2 起使用 **HLS 正式签名**（证书 CN=HLS, O=HLS，SHA-256 指纹 `87:7A:3B:A6:63:F6:65:F5:F6:9A:D6:5D:D8:14:FA:CB:86:56:E5:36:43:47:03:91:4B:80:D4:19:01:5A:CA:05`）。
> 从 0.4.1 及以前的调试签名版升级，需**先卸载旧版再安装**（签名变更无法覆盖更新）。

## 构建

需要 JDK 17 + Android SDK（build-tools 34.0.0、platform android-34）。

```bash
bash scripts/decode-assets.sh   # 先还原二进制资产（图标/引擎/词库/截图，仓库中以 base64 存储）
# 瘦身版 / 完整版（完整版需自备 TinyASR 中文模型 zh.tzf.gz）
bash build.sh slim
bash build.sh full
```

正式签名通过环境变量注入（密钥不进仓库）：

```bash
KEYSTORE=/path/to/your.jks KEY_ALIAS=your-alias KEYSTORE_PASS=*** bash build.sh all
```

不设环境变量时使用本地 debug 签名（仅供开发）。

## 隐私说明

本输入法不收集、不记录、不上传任何用户数据。语音仅在设备本地转写，录音文件用后即删。唯一的网络请求是向 `api.hls.gt.tc` 检查版本更新与下载模型/APK，不携带任何个人信息与输入内容。

## 许可证

[灵月语音输入法开源许可 1.0](LICENSE)：免费使用；商用需作者同意；使用需声明来源（来自 HLS / 灵月）；欢迎赞助。
第三方组件（TinyASR、Silero VAD 等）保留各自许可证，见 [NOTICE](NOTICE)。

## 赞助

如果这个输入法帮到了你，欢迎请作者喝杯咖啡 ☕

![支付宝赞助码](https://api.hls.gt.tc/voiceime/docs/alipay-sponsor.jpg)

支付宝扫一扫就行，多少随意。
