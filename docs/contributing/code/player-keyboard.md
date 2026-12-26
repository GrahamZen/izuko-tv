# 播放器键盘与焦点

`PlayerKeyboardScope(controllerState, modifier, content)` 定义使用播放器作为默认键盘目标的子树。
`VideoScaffold` 包含独立播放器的 scope，`EpisodeScreen` 的 scope 覆盖整个播放页面。
预览按键阶段将快捷键交给 `PlayerControllerState` 持有的处理器，因此标签页、按钮、列表和进度条持有焦点时，
Space、方向键和其他播放快捷键仍作用于视频。嵌套 scope 的外层先消费事件，每个事件只处理一次。

`PlayerGestureHost` 组装并通过 `DisposableEffect` 注册快捷键处理器，使用当前 seek、快进、音量、倍速和切换回调。
最后一次注册生效；只有当前处理器的注销才能清除注册。播放器节点负责 Enter / NumPadEnter 拦截、焦点和手势。
Enter 激活页面内其他控件，Tab 保持焦点遍历。
快捷键只接受未按住 Ctrl、Alt 或 Meta 的 KeyDown；Shift 可用于音量微调。
被拒绝的按键直到 KeyUp 都交给页面控件，提前松开修饰键也不会触发播放器快捷键。

scope 使用 `InterceptPlatformTextInput` 统计正在运行的输入法会话，进入会话前增加计数，结束时在 `finally` 中减少。
计数由同一 controller 的 scope 共享，内部输入框的会话也能阻止外层 scope 分发快捷键。
有输入会话时，文本、空格和方向键交给输入框；输入状态只由输入法会话判断。
输入开始会取消正在等待或执行的键盘快进；只有已处理的 KeyDown 对应的 KeyUp 才能触发快捷键。

`restorePlayerFocusWhenCleared` 是模块内部的焦点回退：移除已聚焦的浮层或清空焦点时，
归还播放器焦点；移动到其他焦点目标时保留该目标。单击或双击视频时播放器取得焦点，鼠标和触摸一致。
鼠标移动、全屏状态变化和弹幕发送不主动移动焦点，正在输入的弹幕框不会因鼠标移动失去焦点。
拥有独立焦点 owner 的弹窗不经过页面 scope。

Android TV 使用自身的遥控器和焦点策略。

## 平板与手机接键盘

触屏的播放页 (`TvEpisodeScreen` 的平板分支) 不用 `PlayerGestureHost`，由 `TabletPlayerKeyboard` 经 `BindPlayerKeys` 把自己的处理器登记给同一个 `PlayerKeyboardScope`；
画面节点挂 `playerKeyFocusHost`，点空白处、关掉输入框之后焦点回到画面。电视上两样都不挂。

键位同电脑版，定义在 `TabletShortcut`，按键怎么变成操作在 `TabletPlayerShortcuts`：

| 按键 | 操作 |
| --- | --- |
| 空格、K | 播放或暂停，暂停时唤出控件 |
| ← / →、J / L | 快退或快进 5 秒、10 秒，提示同双击两侧 |
| 按住 → | 按设置里的长按倍速播放，松开恢复 |
| Shift + → | 快进 N 秒，同底下那一排的按钮 |
| ↑ / ↓、Shift + ↑ / ↓ | 调节音量 5%、设备的最小一档 |
| M、D、S、I | 静音、弹幕开关、截图、播放信息 |
| F，焦点在画面上时的 Enter | 切换全屏 |
| P / N、Page Up / Page Down | 上一集、下一集 |
| G | 跳转到指定时间 |
| `[` / `]` 或 X / C，`\` 或 Z，1 / 2 / 3 | 减速、加速，恢复原速，对应倍速 |
| ? | 列出全部快捷键，接着键盘时 ⋮ 里也有这一项 |
| Esc | 逐层退出抽屉、全屏、面板，再离开播放页 (`TabletPlayerBackKeys`) |

iOS 的硬件键盘没有按键连发，所以按住 → 靠计时判断，← 与 J / L 按住不连着跳。锁屏按钮只锁触摸。

安卓上接上或断开键盘、手柄时系统不重建界面，播放不停：`MainActivity` 的 `configChanges` 里有 `keyboard|keyboardHidden|navigation`，接没接键盘由 `LocalConfiguration` 看。蓝牙键盘闲置一会儿就断开，看片时会反复碰到。
