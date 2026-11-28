# Passport Wubi86 2.0

BlackBerry Passport Android 改机专用的极简五笔86输入法。主要目标设备为 G99、8GB 内存、Android 16；现有 Android 11 Passport 仅用于基础兼容冒烟。它只显示一行候选栏，主要接收实体键盘事件，离线运行，不申请网络权限。

完整需求见 [`docs/PassportWubi86_Codex_Handoff.md`](docs/PassportWubi86_Codex_Handoff.md)。

## 当前实现

- 设置页的「主题」可选跟随系统、浅色和深色，同时应用到设置页、词库编辑页和候选栏。默认跟随系统。
- 设置页顶部提供普通多行输入和密码掩码测试框。测试内容不保存。
- 中文界面默认五笔，`Z+Space` 在五笔和英文之间切换。设置页右上角的语言按钮可选择简体中文、English、日本語或한국어。英文配置只输入英文，日语和韩语配置用同一组合键切换本语和英文。
- 英文模式内置 30,000 个离线词条，点击候选可补全或纠正拼写。「英文输入」有六个独立开关，默认仅开启补全与拼写建议。系统设置等普通搜索框支持手动点选英文候选。输入框请求停用字典建议时，自动大写、双空格出句号与空格纠错继续遵循该限制。
- 英文可选点候选后加空格、快速双按实体空格输入句号、句首自动大写、下一词联想和空格自动纠错。只有两个独立的实体空格按键才可触发句号。空格自动纠错保留词库已有词和不确定的拼写。
- 英文词库和联想数据基于 SymSpell v6.7.3。来源与许可随 APK 收录在 assets/EnglishWords-NOTICE.txt。
- 四码不自动提交，无候选也能继续输入；Space 选当前页首项，Enter 原样提交编码。
- Z 短按为 `z`，单独保持 1 秒为 `Z`，按住 Z 加第二键进入 Fn 层。
- 在「设置 → Z 数字／符号层 → 自定义 Z 组合键」选择任一字母键，可将输出改成字符、表情或单行短文本。保存后下一次按住 Z 生效，候选栏提示同步更新，可单键或整层恢复默认。
- 其他字母单独保持 450 ms 输出大写。
- 编码为空时，先按住 X 约 250 ms 进入编辑层：A/C/V 为全选/复制/粘贴，J/L/K/I 为左/右/下/上移动光标。
- 设置页可调整普通字母、Z、X 的按压时长，并可关闭 X 编辑层；新设置从下一次按键生效。
- 编码始终显示；精确编码候选完整保留，并用同前缀词条补足至最多 20 个。候选栏按每个候选的实际排版宽度尽量放满，放不下时用左右按钮翻页；非精确候选旁以小号蓝字提示下一键。
- Android 16 及以上请求隐藏输入法导航栏中的地球键。需要切换时，可从应用设置打开输入法选择器，或点左侧「五／EN」（系统要求提供切换入口时）。
- 各词库分别支持 UTF-8 TXT 导入替换、导出、分页编辑和重新加载。导入前验证文件格式。
- 新装默认使用手机优化的 Minimal 词库。升级或重启会保留各 Android 用户的活动词库。`release/` 提供可单独导入的同版 TXT。
- Minimal 补充了花儿五笔符号码表，可用 `zzts` 输入常用特殊符号、`zzxx` 输入小写希腊字母、`zzxd` 输入大写希腊字母、`zzsx` 输入数学符号、`ofhb` 输入货币符号。升级后可导入新版 Minimal 使用新增符号。
- Debug 构建通过 `PassportKey` 标签记录物理按键映射，不记录输入框正文。

## 日语、韩语和词库

- 日语用罗马字输入，如 `nihon`。候选栏显示词库匹配、平假名和片假名。用 Space 选择当前页首项，Enter 提交平假名。一次转换当前读音，长句可按词提交。
- 韩语用两式键盘，如 `dkssud` 输入「안녕」。Space 提交并加空格，Enter 仅提交。用 Shift 或长按输入双辅音，候选可直接点选。
- 日语、韩语均附少量测试词条。组字本身可离线使用，日语汉字转换和韩语扩展候选取决于当前词库。
- 五笔格式为每行 `编码,候选1,候选2`。日语、韩语使用相同分隔形式，首列分别为平假名读音、韩文读音。
- 英文词库每行一个小写单词，靠前的词优先。下一词词库每行以 Tab 分隔前一个词和候选词。支持空行和以 `#` 开头的注释行。

## 构建

已验证环境：Android Gradle Plugin 8.10.0、Gradle 8.11.1、Kotlin 2.2.10、JDK 21、compileSdk/targetSdk 36。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat testDebugUnitTest assembleDebug
```

调试 APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。

## 安装与启用

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

安装后打开“Passport Wubi86”，按设置页的两步启用并选择输入法。连接 Passport 前先执行 `adb devices` 确认授权。

## 词库格式

```text
编码,候选1,候选2...
```

编码为小写 `a-z`，空行和 `#` 开头的注释忽略。同编码多行按出现顺序合并。ASCII 逗号候选使用 `zzm,,` 形式。V1 不是完整 CSV：引号和反斜杠是字面字符。

## 实机验证

按 [`docs/device-keymap.md`](docs/device-keymap.md) 记录最终 G99/Android 16 ROM 的 Linux 输入事件与 Android KeyEvent 对照。现有 Android 11 Passport/Q30 测试机已完成安装、IME 注册、设置页、候选栏和分页编辑器冒烟；ADB 注入不能代替最终物理组合键验证。
