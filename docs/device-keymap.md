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
