# 桌宠小助手 · CuteDog

糯米是一只住在 Android 桌面的萨摩耶。可以轻抚、喂零食、投球、提醒待办，也可以按住麦克风聊天或整理日常。当前源码为 **0.2.1-preview.16**，使用豆包实时语音，在本机 Android 15 上验收。

**[下载当前 APK · preview.16](https://github.com/Hank-Zhang166/CuteDog/releases/download/v0.2.1-preview.16/CuteDog-0.2.1-preview.16.apk)** · [最近三个版本](docs/release-process.md#当前下载) · [本机构建](#构建)

这三个预览版使用同一应用 ID `com.cutedog.app.motionpreview`。更新时保留原应用并直接安装新包。若 Android 提示签名不一致，先核对来源和证书，卸载会清空本机记录。

![萨摩耶站姿](art/live2d/poses/Stand.png)

小狗平时在原地玩耍。摸爪时先转移重心，碰到哪只就抬哪只。点投球时它会起跳，在空中接住球。点喂食，吃完会高兴地蹦起来。可编辑的动作库保留 56 项动作、4,166 张播放帧，原画以 24 fps 采样。头颈摆动、步态重心与跳跃高度在绘制时按帧间进度计算。[动作制作与校验](art/live2d/review2/integration/README.md)

## 使用

- 允许悬浮窗后，打开桌宠小助手即可召唤糯米。切换普通应用时它也会留在上层，无需使用情况访问权限。
- 双击打开互动菜单，点面板外收起。默认 10 秒没有互动会跳出屏幕再探头，可在菜单中关闭。拖到边缘继续向外推，立即触发贴边，无需停留。探头面积缩小一半，小尺寸保留至少 48 dp 的触摸区。轻点脑袋跳回，按住 0.2 秒后沿边移动，向内拉回全身。
- 轻点头、身子、腿或尾巴，糯米会回应。双击菜单点选动作即可，点面板外收起。选「陪我休息」后不操作，同样会在 10 秒时跳向最近的边缘。
- 直接按住糯米或探出的头 1 秒，看到麦克风再说话。松手发送，滑开取消。也可以按住菜单或「陪伴」里的麦克风。首次授予麦克风权限后要再按一次。说“明天九点提醒我要在明晚五点开会”或“明晚五点开会，明天九点提醒我”，可以在备忘录里分别核对提醒和开会时间，点保存才会创建提醒。[七项语音指令示例](docs/interaction-review.md#语音指令)
- 在「豆包实时语音」中填写语音 API Key。搜索使用独立的豆包搜索 Custom API Key。首次使用桌宠语音，在「小狗」页顶部点「启用桌宠麦克风」，并确认将录音实时发给豆包。[配置和交互说明](docs/interaction-review.md)
- 首页六张卡片可直接新增记录或抽签。下方可以展开最近的行程、查看最近五条待办和一个月内的纪念日。和糯米相伴的天数在「纪念日」里。细节设置按类别进入，问候与收藏在「小狗 → 每日问候」。备忘录可以识别“明早9点开会”等写法。自选日期、时间和提前量以滚轮调整。小狗身旁只显示到点的待办提醒，直接勾选即可完成。要在锁屏时收到提醒，请允许通知和精确闹钟。错过的提醒会在下次唤醒时补查，系统省电策略仍可能造成延迟。[提醒与重复规则](docs/reminders.md)
- 菜单内置 162 款食物。新菜单每餐先启用 6 款，下方灰色候选点「启用」即可加入抽选。已保存的菜单保留原有内容。出门清单有 12 套模板，可点「选模板」添加。其他示例只在核对并保存后写入。
- 在底部「旅行计划」为每次旅行单独建档，选开始和结束日期，左右滑动时间轴切换日期。在最后一站下方点「添加一站」，填写起止时间、地点、备注和截图。可选游玩、早午晚饭、通勤、住宿，游玩时可给同一地点添加多个子地点。可以说“记个行程，明天下午两点到三点半，坐地铁去植物园，备注西门入园”，确认后保存。再问“下一站去哪”即可查询。附件按三列等比缩小，点开可看大图。点「导出长图」，可选整趟或当天、是否带图，图片仍按三列排布，直接保存 PNG 到手机相册的 CuteDog 相簿。
- 问“今天中午我吃什么嘛？”时，糯米从实际启用的正餐里抽一次，写入抽签记录，并将中奖菜名交给豆包朗读。语音设置里的「朗读日常查询结果」默认关闭。开启后，豆包也能朗读行程、待办、出门清单和纪念日的简短回答。截图、经期和物品位置的查询详情仅在本机显示。
- 经期与纪念日问候默认关闭。物品照片压缩后保存在本机，删除记录时一起移除。日常资料库不会作为聊天上下文上传，备忘录导出仅包含备忘事项。使用语音时，本次录音会实时发送给豆包，听写会进入本机聊天记录及其导出文件。识别出的日常指令会从后续联网对话的上下文中排除。只想留在本机的内容，请从首页进入工具手动填写。
- 「陪伴」可配置支持 OpenAI 兼容接口的 HTTPS 服务和自己的密钥。聊天需要联网，待办、桌宠和每日短句可离线使用。[模型服务与记忆设置](docs/ai-design.md)

## 构建

在本机使用仓库自带的 Gradle Wrapper、JDK 17、Android SDK 35 和 Python 3.11 或更新版本。按[本机构建与测试说明](scripts/README.md)配置环境后，从仓库根目录运行以下 PowerShell 命令。

```powershell
python -m pip install -r scripts/artwork-requirements.txt
.\gradlew.bat -I tools/preview/motion-preview.gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

预览 APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。省略 `-I` 参数会构建默认包 `com.cutedog.app`，与预览版各自保存数据。设备验收只在本机 Android 15（API 35）专用模拟器上进行。

[验收安装包与覆盖升级](docs/final-apk-validation.md) · [检查深度休眠提醒](docs/reminders.md#系统恢复验收) · [发布与保留规则](docs/release-process.md)

## 制作资料

[Live2D 基础工程 ZIP](https://github.com/Hank-Zhang166/CuteDog/releases/download/v0.2.1-preview.4/CuteDog-Live2D-project.zip) · [原始设计参考](art/samoyed/) · [Cubism 编辑模型](art/live2d/editor/CuteDog.cmo3) · [Cubism MCP](tools/cubism-mcp/README.md) · [Android 播放资源](app/src/main/assets/pet3d/) · [原始需求](docs/原始需求.md)
