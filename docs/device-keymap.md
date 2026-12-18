# Passport 实体键映射记录

状态：当前连接的 Q30 测试机由系统报告为 Android 11 Passport (`wolverine`)；0.2.0 已覆盖安装并确认设置页与 IME 注册，实体组合键待用户手动验证。最终 G99 / Android 16 设备尚未做物理键验证。

## 设备信息

| 项目 | 实测值 |
|---|---|
| 机型 | 旧测试机：BlackBerry Passport (`wolverine`)；目标 G99 设备待测 |
| ROM / 构建号 | 旧测试机未记录完整构建号；目标设备待测 |
| Android / SDK | 旧测试机：Android 11 / API 30；目标：Android 16 / API 36 |
| `wm size` | 旧测试机：1440×1440；目标设备待测 |
| `wm density` | 旧测试机：440 dpi；目标设备待测 |
| 键盘设备名与 `/dev/input/eventN` | 待测 |

## 原始输入层

```powershell
adb shell getevent -pl
adb shell getevent -lt
```

识别键盘节点后，将第二条缩小为 `adb shell getevent -lt /dev/input/eventN`。依次按 A–Z、Space、Backspace、Enter，记录 down/up。

## Android KeyEvent

安装 debug APK、启用本输入法并聚焦测试文本框：

```powershell
adb logcat -v time -s PassportKey:D
```

| 物理键 | Linux code | Android keyCode | scanCode | down/up | repeat | 修正 |
|---|---:|---|---:|---|---|---|
| A | 待测 | 待测 | 待测 | 待测 | 待测 | 无/待定 |
| Q | 待测 | 待测 | 待测 | 待测 | 待测 | 无/待定 |
| Z | 待测 | 待测 | 待测 | 待测 | 待测 | 无/待定 |
| Space | 待测 | 待测 | 待测 | 待测 | 待测 | 无/待定 |
| Backspace | 待测 | 待测 | 待测 | 待测 | 待测 | 无/待定 |
| Enter | 待测 | 待测 | 待测 | 待测 | 待测 | 无/待定 |

若映射异常，在 `KeyMapper.kt` 集中增加有设备证据的转换，不直接修改系统键位文件。

旧测试机同时安装了 Key Mapper，它会自动切换默认 IME；这属于测试环境冲突，不作为目标设备行为。旧机上已确认 APK 可安装、IME 可注册、12,595 编码的 Minimal 可加载、单行候选栏可显示、分页词库编辑器可绘制且不再因整表布局卡死。ADB 注入事件的 `deviceId=-1 / scanCode=0` 不作为物理键映射证据。

## 组合键实测

- [ ] Z 短按为 z；约 900 ms 为 z；约 1100 ms 为 Z。
- [ ] Z 保持超过 1 秒再按 Q，只输出 1。
- [ ] Z→Q→Q 松开→Z 松开，以及 Z→Q→Z 松开→Q 松开，都只输出 1。
- [ ] 按住 Z 依次 W/P/W/Y，输出 2026。
- [ ] Z+Space、Z+Enter、Z+Backspace 覆盖有/无编码。
- [ ] 快速依次敲 z、m 后 Space，输出词库中的中文句号。
- [ ] 普通字母交叠、长按和退格连删正常；切换应用无卡住的 Fn。
- [ ] X 短按为 x、长按为 X；预按不足 250 ms 的 xa/xc/xv/xj/xl/xk/xi 都是普通输入。
- [ ] 空编码时预按 X 后，A/C/V 分别全选、复制、粘贴。
- [ ] 空编码时预按 X 后，J/L/K/I 分别左、右、下、上；按住方向键可重复，松开 X 立即停止。
- [ ] 五笔编码非空时禁止 X 层；Z+X 始终输出 `(`；反向松键不泄漏字母。

## P26 实测记录（2026-12-11）

用 debug 版 `PassportKey` 日志和 `adb shell getevent -pl`、`dumpsys input` 在一台 P26 上记录（系统属性 `ro.product.model` 为 `Q25`，Android 14）。

| 输入设备 | `/dev/input` | Android 设备名 | 说明 |
|---|---|---|---|
| 实体键 | `event2` | `P26-keyboard` | A–Z、Space、Enter、Backspace。Backspace：`KEYCODE_DEL`，scanCode 14，source `0x101` |
| 键盘触摸面 | `event3` | `touch_kbd` | Sources: KEYBOARD、MOUSE、TOUCHPAD。在键面滑动会发出方向键 |

键盘触摸面：
- 上下滑动发出 `KEYCODE_DPAD_UP`（scanCode 103）和 `KEYCODE_DPAD_DOWN`（scanCode 108），source `0x101`，flags `0x8`；设备也声明了 `KEY_LEFT` / `KEY_RIGHT`。每次为相隔 2–4 ms 的 down/up，无 repeat。
- 没有收到 generic motion 或 trackball 事件；开发者选项的“指针位置”不显示轨迹。
- 按实体键时手指会擦到触摸面：记录到 Backspace 按下 25 ms 后出现一次 `DPAD_DOWN`。
- 系统设置中有 `TOUCH_ENABLE=1` 和 `KEYBOARD_MODE=keyboard`（`settings list system`），可能是厂商开关，未改动、未验证。

键盘触摸面（2026-12-12 补测，`getevent -lt /dev/input/event3`，“键盘模式设置”为 keyboard）：
- 一次滑动发出 2–4 个同方向方向键：慢速上下滑 2 个（偶尔 3 个），相隔 44–125 ms；快速轻扫 2 个，相隔 17–26 ms；左右滑 3–4 个，相隔 35–62 ms。两次滑动之间至少相隔约 390 ms。
- 左右滑动确实发出 `KEY_LEFT` / `KEY_RIGHT`。
- 手指静放在键面上不发事件；约 45 秒正常打字没有误触发方向键。
- `getevent -pl` 显示该设备声明了多点触控（5 指，`ABS_MT_POSITION_X` 0–3232，`ABS_MT_POSITION_Y` 0–906，压力 0–255），但 keyboard 模式下只发方向键，应用拿不到触点位置。
- 系统设置“键盘模式设置”可切换 keyboard / mouse（`settings get system KEYBOARD_MODE`）。mouse 模式下键面变成触控板，屏幕上出现鼠标指针，不适合打字，不采用。

应用内处理见 `KeyMapper.isSurfaceGesture` 和 `SurfaceGestureGate`（设置项“键盘表面滑动”）。

## Titan 2 Elite 实测记录（2026-12-18）

设备：Unihertz Titan 2 Elite，`ro.product.model` = `Titan_2`。键盘设备名 `TitanKey`（`/dev/input/event5`），布局文件 `/system/usr/keylayout/TitanKey.kl`、`/system/usr/keychars/TitanKey.kcm`。另有 `touchPad`（event4，键盘触控面），但滑动时 IME 没有收到任何事件。

| 实体键 | scanCode | IME 收到的 keyCode | 备注 |
|---|---|---|---|
| 左 Shift | 42 | `KEYCODE_SHIFT_LEFT` | meta `0x41` |
| 右 Shift | 54 | `KEYCODE_CTRL_LEFT` | 系统把它当 Ctrl（meta `0x3000`），不是 Shift |
| Alt | 56 | `KEYCODE_ALT_LEFT` | 按住时字母带 meta `0x12`，kcm 给出键帽符号（A→`*`、E→`2`…） |
| Sym | 253 | `KEYCODE_SYM` | kl 写 `AGUI_SYM`，但到 IME 时就是标准 `KEYCODE_SYM`，meta `0x4` |
| Fn | 251 | `403`（厂商键码） | IME 能收到，系统不占用 |

- 单独轻按 Shift 或 Alt 再松开，下一个字母的 meta 为 0：系统不做粘滞，需要 IME 自己做一次性锁存。
- Shift+Sym：系统吞掉 Sym 的按下事件，只送来 Sym 抬起，并把 Shift 抬起标为取消（flags `0x2c`）。所以 Shift+Sym 不能用作快捷键；emoji 改为双击 Sym。
- Back（158）、Home（102）、App Switch（580）是触控键，IME 不处理。
