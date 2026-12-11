# Passport Wubi86 — Codex 项目交接

规格版本：**1.2.0**  
对应应用版本：**0.2.0**（功能已实现；G99 最终实机验证仍待完成）
日期：2026-09-16  
主要目标机：BlackBerry Passport 外形改装机，G99、8 GB 内存、Android 16；现有 Android 11 Passport 仅作基础冒烟测试，不要求完美适配。

> **适用范围（2026-12-11）：** 本规格只适用于五笔、英文、日语和韩语配置。繁體中文（香港）速成配置的 Space / Enter / 候选选择 / 学习规则见 [`quick-spec.md`](quick-spec.md)；本文第 6 节和第 13 节不适用于该配置。五笔行为保持冻结。

## 1. 目标与冻结范围

实现一款极简、离线、物理键盘优先的五笔86 Android IME。普通输入时只显示单行候选/状态栏，不显示整块触屏键盘。V1 保留五笔、英文、大小写、Z 符号层、X 编辑层、候选分页以及单一词库管理。

本版正式冻结以下新增规则：

- **Z 层完全保留原来的数字、符号和模式操作，不再占用 Z+A/C/V/X 做编辑命令。**
- 新增 **X 编辑层**：X+A 全选、X+C 复制、X+V 粘贴；X+J/L/K/I 分别左、右、下、上移动光标。
- X 是常用五笔字根，不能完全照搬 Z 的即时组合判定。X 必须先保持约 250 ms，并且五笔编码缓冲区为空，随后按下映射键才进入 X 层。
- 设置页允许调整影响手感的时长并关闭 X 层；第一版键位固定，不制作通用按键映射器。

早期讨论过的“用 Z+A/C/V/X 替换符号”以及“长按这些 Z 组合执行编辑命令”均已被本版替代，不实施。

## 2. 屏幕、界面与默认状态

- 使用 dp/sp 和运行时窗口宽度布局，不按 1440 像素硬编码。G99/Android 16 是最终调校基准。
- 普通状态只显示一行：模式标记“ 五 / EN ”、当前编码、候选、固定左右翻页区。没有候选但编码非空时显示原始编码，不显示“无候选”。
- 左右翻页触摸区建议从 36–44 dp 起调；长编码允许显示末尾或横向滚动，内部缓冲区不得截断。
- 按住 Z 时显示 Z 层提示；X 达到预按阈值时显示 `X层  A全选 C复制 V粘贴  J← I↑ K↓ L→`。提示只遮盖显示，不改变底层编码、候选和页码。
- 服务首次创建或重建时默认五笔，不记忆上次英文状态。同一次服务运行可保留当前模式；切换输入框时清空旧输入会话的未提交状态。
- 声音和震动默认关闭。

## 3. 普通字母、大小写与模式

| 操作 | 五笔模式 | 英文模式 |
|---|---|---|
| 短按 A–Y | 小写字母追加到编码缓冲区 | 小写直接上屏 |
| 单独短按 Z | 追加普通编码 `z` | 直接上屏 `z` |
| 单独长按 A–Y | 先处理既有编码，再直接上屏对应大写 ASCII | 同左 |
| 单独长按 Z | 直接上屏 `Z` | 同左 |

普通字母长按默认 450 ms，可在设置中调整；X 单独释放仍遵守同一阈值。Z 单独长按默认 1000 ms，单独设置。为避免先输出小写再撤销，字母均在释放或被后续键结算时决定。

普通字母发生重叠按压时，下一键按下前把尚未释放的上一普通字母按短按结算，保持 keyDown 顺序。只有没有进入任何功能层并单独保持到阈值的字母才输出大写。

## 4. Z 功能层：原规则不变

下文 `Z+X` 指先按住 Z，再按 X；`z x Space` 指各键依次完整按下、松开，两者不能混淆。

```text
实体键       Q W E R T Y U I O P
按住 Z 输出  1 2 3 4 5 6 7 8 9 0

实体键       A S D F G H J K L
按住 Z 输出  @ # $ % = : ; ' "

实体键       X C V B N M
按住 Z 输出  ( ) ? ! , .

Z + Space      五笔 ⇄ EN
Z + Enter      处理当前编码后请求字面换行
Z + Backspace  按第 6 节的上下文规则退格
```

Z keyDown 只进入 `Z_PENDING`，不立即产生字符。Z 尚未释放时出现第二键，立即转为 `Z_FN_ACTIVE`，取消本次 z/Z；映射动作只执行一次，相应的 keyUp 被吞掉。即使 Z 已按住超过 1 s，再按 Q 也只能输出 `1`，不能先输出 `Z`。Z 的 1 s 判定只在没有第二键、最终释放 Z 时进行。

同一次保持 Z 可以依次输入多个 Fn 字符。Z 自动重复不是第二键。已经处于 Z 层时按 X 必须输出原符号 `(`，不能启动 X 层；先按下的 Z 拥有优先权。

Fn 数字和标点直接上屏，不进入编码、不承担数字选词。若五笔缓冲区非空，先“结束编码”，再输出 Fn 字符。Z+Space 先结束编码再切换；Z+Enter 先结束编码再提交 `\n`；Z+Backspace 与普通退格使用相同边界。

## 5. X 编辑层：新增冻结规则

### 5.1 固定映射

| 组合 | 动作 | 实现建议 |
|---|---|---|
| X+A | 全选 | `performContextMenuAction(android.R.id.selectAll)` |
| X+C | 复制 | `performContextMenuAction(android.R.id.copy)` |
| X+V | 粘贴 | `performContextMenuAction(android.R.id.paste)` |
| X+J | 光标左移 | `KEYCODE_DPAD_LEFT` |
| X+L | 光标右移 | `KEYCODE_DPAD_RIGHT` |
| X+K | 光标下移 | `KEYCODE_DPAD_DOWN` |
| X+I | 光标上移 | `KEYCODE_DPAD_UP` |

方向键在实体布局上形成十字：

```text
    I 上
J 左  K 下  L 右
```

全选、复制和粘贴优先调用编辑器语义动作，不补发 Ctrl+A/C/V，避免目标应用重复执行。标准文本框通常支持；密码框、安全输入框和少数自定义编辑器可能拒绝。失败时不泄漏 x/a/c/v，也不读取或显示剪贴板内容。

四向移动统一向当前编辑器发送成对的 DPAD keyDown/keyUp。J/L/K/I 首次按下移动一步；物理 repeat 只对方向键继续移动，松开任一相关键立即停止。上下移动在多行文本框中通常有效；单行框、网页编辑器或自定义控件可以忽略事件或用于移动界面焦点，必须实机记录，不能承诺所有应用一致。

### 5.2 进入条件与冲突消解

X keyDown 后先进入 `X_PENDING`，不立即输出。仅当以下条件同时成立，映射键 keyDown 才进入 `X_FN_ACTIVE`：

1. X 层设置为启用；
2. 当前五笔编码缓冲区为空；
3. X 从 keyDown 到第二键 keyDown 已保持至少 `xFnHoldMs`，默认 250 ms；
4. 第二键属于 A/C/V/J/L/K/I；
5. 当前没有 Z 层或另一待处理组合。

是否进入 X 层在第二键首次 keyDown 时一次性决定：

- 第二键到来早于 250 ms：立即把 X 按普通短按 `x` 结算，再按普通规则处理第二键；即使两键继续保持，也不能在稍后突然变成功能。
- 五笔缓冲区非空：X 永远是普通五笔编码，`xa/xc/xv/xj/xl/xk/xi` 不触发动作。
- 第二键不在映射表：把 X 按普通短按结算，再正常处理第二键。
- X 单独释放：不足普通字母阈值为 `x`，达到普通字母阈值为 `X`。
- X 已保持超过普通大写阈值后再按映射键：只要满足其余条件，仍优先进入 X 层，不先输出大写 X。
- X 层一旦成立，本次 X 和第二键均归 IME 所有；任意释放顺序都不得补出字母。
- 焦点切换、连接失效、取消事件或服务销毁时直接取消待定 X，不输出字符、不执行延迟动作。

X 先按、随后按 Z 时，Z 不属于 X 层映射：先把 X 结算为普通 `x`，再让 Z 按正常规则进入 `Z_PENDING`。不允许 Z 层和 X 层嵌套。

当前 Minimal 词库中有 380 个编码以 `x` 开头；`xa/xc/xv/xj/xl/xk/xi` 开头的记录分别为 14/19/13/12/3/16/5 条。预按门槛与“缓冲区必须为空”是功能正确性要求，不能为了追求与 Z 完全相同的即时手感而删除。

## 6. 编码与 Space / Enter / Backspace

五笔模式按完整缓冲区精确查词库。达到四码不自动上屏；超过四码、无候选仍可继续追加，不清空、不拒绝。V1 不做前缀候选或联想。

“当前页首选”是当前显示页的第一个候选。“结束编码”是：有候选则提交当前页首选，无候选则提交原始编码，然后清空编码、候选并回第一页。

| 状态 | Space | Enter | Backspace |
|---|---|---|---|
| 五笔，编码非空，有候选 | 提交当前页首选并清空；不附加空格 | 原始编码上屏并清空；不附加换行 | 只删最后一码并刷新候选 |
| 五笔，编码非空，无候选 | 不做事，完整保留编码 | 原始编码上屏并清空；不附加换行 | 只删最后一码 |
| 五笔，编码为空 | 普通半角空格 | 普通系统 Enter | 普通系统退格 |
| 英文 | 普通半角空格 | 普通系统 Enter | 普通系统退格 |

| 组合 | 编码非空 | 编码为空 |
|---|---|---|
| Z+数字/标点 | 先结束编码，再输出 ASCII | 直接输出 ASCII |
| Z+Space | 先结束编码，再切换模式 | 切换模式 |
| Z+Enter | 先结束编码，再请求字面换行 | 请求字面换行 |
| Z+Backspace | 与普通 Backspace 相同，先删编码 | 普通系统退格 |
| X 层 | 不允许启动，按普通字母处理 | 执行对应编辑/光标动作 |

普通 Enter 尊重编辑器动作；Z+Enter 优先提交字面 `\n`，不主动调用发送或搜索。单行或受限输入框可能拒绝换行。

例：`hello` 无候选时按 Space 无动作，继续输入仍完整保留；Enter 输出 `hello`。`z m Space` 输出词库中的 `。`，Z+M 输出 `.`。`c t Enter` 输出 `ct`；大写 `CT` 使用两次单键长按。

## 7. 候选与分页

- 候选按词库出现顺序排列，不按频率或历史重排。
- 根据实际文字宽度与内边距动态分页，不固定每页个数；左右翻页按钮始终保留固定区域。
- 第一页禁用左键，末页禁用右键；编码改变回第一页，上屏后清空。
- Space 选择当前页第一项；其他项只通过触摸点击。Fn 数字不选择候选。
- Z/X 提示遮盖候选时保留底层页码和候选状态。
- 超长单个候选可独占一页并视觉省略，点击仍提交完整字符串；空列表不能产生空页或越界。
- V1 不做滑动翻页。

## 8. 单一词库与 Minimal 测试资源

同目录附件 `PassportWubi86_Minimal.txt` 是用户上传 Minimal 词库的原样副本，可作为首次安装的可选默认测试词库，也允许空词库启动后手动导入。

| 项目 | 已核对结果 |
|---|---|
| 编码 | 合法 UTF-8，无 BOM |
| 文件大小 | 120,990 字节 |
| 总行数 / 非空记录 | 12,597 / 12,595 |
| 不同编码 | 12,595，无重复编码行 |
| SHA-256 | `2CA0AA391EA6FEFEB50EC0C0C2681D8BDEBF8CE94A19714EE6B8ADD5A43A2D43` |

固定格式：UTF-8，兼容文件开头 BOM；每行 `编码,候选1,候选2...`；忽略空行和 `#` 开头注释。重复编码跨行合并，候选保持出现顺序，不排序、不去重。编码建议校验为非空 `[a-z]+`，不限制四码；空文件有效。

```text
zm,。
zn,，
zh,:
zzsx,<,>,±,×,÷,/,≠,≤,≥
zzxx,α,β,γ,δ,ε,θ,μ,λ,π
zzbd,~,`,"",(),{},[],^,\,|
zzm,,
```

`zzm,,` 必须解析成编码 `zzm`、唯一候选 ASCII 逗号。建议用首个逗号分离编码和载荷；载荷恰为 `,` 时按单一逗号候选处理，否则再按逗号拆分。不引入完整 CSV 引号和反斜杠转义。坏 UTF-8、缺分隔符、空编码或非法空候选应报告行号并使整个操作失败。

永远只有一个活动词库：

| 操作 | 必须行为 |
|---|---|
| 导入替换 | 完整读取、解析成功后才替换；取消或失败保留旧文件和索引 |
| 导出 | 导出活动原文为可重新导入的 UTF-8 TXT，不导出缓存 |
| 编辑 | 纯文本分页编辑；保存前完整校验，失败保留旧词库和草稿 |
| 重新加载 | 成功后立即切换不可变索引；失败继续使用旧索引 |

活动文件放应用私有目录，使用临时文件和备份可靠替换。升级 APK 不能覆盖用户已经导入或编辑的词库。重新加载成功后保留当前编码、重新查询并回第一页。

## 9. 设置页

保持单页、低复杂度。除启用/选择输入法入口与词库管理外，增加“按键手感”区域：

| 设置 | 默认值 | 建议范围 | 行为 |
|---|---:|---:|---|
| 普通字母长按大写 | 450 ms | 300–800 ms | 包括 X 单独长按；50 ms 步进 |
| Z 单独长按大写 | 1000 ms | 600–2000 ms | 100 ms 步进 |
| X 功能层预按 | 250 ms | 150–500 ms | 50 ms 步进 |
| 启用 X 编辑层 | 开 | 开/关 | 关闭后 X 永远按普通字母处理 |

设置显示实际毫秒值，提供“恢复默认”。修改后立即保存，只影响下一次新按压；已经开始的按压使用 keyDown 时的设置快照，避免滑动设置时改变半途手势。使用本地 SharedPreferences 或 DataStore，不需要网络或额外权限。

Z 和 X 的键位说明只读展示。V1.2 不允许逐键改映射、不增加任意宏、不开放 repeat 速度；方向键沿用系统重复节奏。以后若实测确有需要，再作为独立需求版本设计。

## 10. 项目结构与核心职责

```text
PassportWubi86/
├── README.md
├── CHANGELOG.md
├── docs/PassportWubi86_Codex_Handoff.md
├── docs/device-keymap.md
├── app/src/main/assets/Minimal.txt
└── app/src/main/java/<package>/
    ├── WubiImeService.kt        # 生命周期、视图、实体按键入口
    ├── KeyInterpreter.kt        # 普通键、Z/X 状态、时长、repeat、所有权
    ├── KeyMapper.kt             # 实机 scanCode/keyCode 差异隔离
    ├── FnMap.kt                 # 固定 Z 字符层和 X 动作层映射
    ├── InputPreferences.kt      # 阈值、X 层开关、默认值与校验
    ├── WubiEngine.kt            # 模式、编码、精确查询与提交语义
    ├── CandidatePager.kt        # 按宽度分页、当前页首选
    ├── CandidateStripView.kt    # 单行候选、翻页、Z/X 提示
    ├── EditorBridge.kt          # 提交、退格、换行、语义动作、DPAD
    ├── DictionaryParser.kt
    ├── DictionaryRepository.kt
    ├── SettingsActivity.kt
    └── DictionaryEditorActivity.kt
```

服务继承 `InputMethodService`，通过 `InputConnection` 输出。Manifest 只声明 IME 必需组件和 `android.permission.BIND_INPUT_METHOD`，不申请 INTERNET。只消费本 IME 已拥有的按压，防止目标应用再收到一次。

核心状态机伪代码：

```text
state = {mode, buffer, candidates, page,
         zState=IDLE, xState=IDLE,
         pendingLetter=null, ownedPresses={}}

onKeyDown(k, event):
    settings = snapshotForThisPress()

    if repeat:
        if owned X-direction press: editor.move(direction)
        else if owned BACKSPACE: backspace()
        return previousOwnership

    if zState != IDLE:
        zState = Z_FN_ACTIVE
        cancel z/Z output
        handle Z map immediately                 # Z+X 仍为 "("
        own second press; return HANDLED

    if xState == X_PENDING and k != X:
        held = event.time - xDownTime
        if settings.xLayerEnabled
           and buffer is empty
           and held >= settings.xFnHoldMs
           and k in {A,C,V,J,L,K,I}:
              xState = X_FN_ACTIVE
              own second press
              if k in {A,C,V}: editor.contextActionOnce(k)
              else: editor.move(directionOf(k))
              return HANDLED
        else:
              settle X as ordinary short x      # 决定后不再转功能
              xState = IDLE
              continue processing k normally

    settle pending ordinary letter as short before next ordinary key

    if k == Z:
        zState=Z_PENDING; remember time/settings; own; show Z hint
    else if k == X:
        xState=X_PENDING; remember time/settings; own
        schedule hint display at xFnHoldMs only when buffer empty
    else if k is other letter:
        remember pendingLetter; own
    else:
        handle Space/Enter/Backspace or pass through

onKeyUp(k, event):
    if canceled/session changed: clear matching state without output
    else if k == Z and zState == Z_PENDING:
        output Z when held >= zLongMs, otherwise ordinary z
    else if k == X and xState == X_PENDING:
        output X when held >= letterLongMs, otherwise ordinary x
    else if pendingLetter matches k:
        output uppercase when held >= letterLongMs, otherwise lowercase
    else:
        consume owned Fn/X-layer release only
    clear matching ownership; restore candidate display when layer ends

onSessionEndOrConnectionLoss():
    cancel every timer and owned pending press
    clear transient buffer/candidates
    never replay an old character or action into the next editor
```

真实实现应使用 deviceId、keyCode、downTime 等识别同一次按压。定时器只负责显示 X 层提示，不能在没有第二键时自动执行动作；进入 X 层必须在第二键 keyDown 当场判断。

## 11. ADB 与 G99 实机验证

在 `docs/device-keymap.md` 记录机型、ROM、SDK、屏幕、密度、键盘设备名，以及每个物理键的 Linux code、Android keyCode、scanCode、down/up、repeat 和修正规则。

```powershell
adb devices
adb shell getprop ro.product.model
adb shell getprop ro.build.version.release
adb shell getprop ro.build.version.sdk
adb shell wm size
adb shell wm density
adb shell dumpsys input
adb shell getevent -pl
adb shell getevent -lt
adb logcat -v time -s PassportKey:D
```

调试日志记录 action、keyCode/name、scanCode、deviceId、repeatCount、metaState、downTime、eventTime 和取消标志，不记录正文。`getevent` 是 Linux 输入层，不能直接当成 Android KeyEvent；映射异常集中收敛到 `KeyMapper`，不把 Root 或修改系统键盘文件作为前提。

必须实测：

1. Z 单按 900/1100 ms 边界；Z 保持超过 1 s 后按 Q 仍只输出 `1`。
2. Z 正常和反向释放顺序；保持 Z 连续输入 `2026`；全部 25 个字符映射均正确，Z+X 仍为 `(`。
3. X 单按小写/大写边界；X 层在预按阈值前后各测试至少 20 次。
4. 阈值前按 A/C/V/J/L/K/I，必须产生普通 `xa/xc/xv/xj/xl/xk/xi` 输入，不执行动作。
5. 阈值后分别测试全选、复制、粘贴和四向移动；A/C/V 不随 repeat 重复，方向键支持重复并在松键后立即停止。
6. 五笔缓冲区非空时所有 X 组合仍是普通编码；缓冲区为空、五笔/EN 两种模式下 X 层可用。
7. Z 先按再按 X、X 先按再按 Z、正常/反向释放、切换应用、来电式焦点中断，均不得卡层或泄漏字符。
8. 多行文本框、单行搜索框、浏览器、常用聊天应用分别记录 DPAD 和上下文菜单动作的真实行为。

`adb shell input keyevent` 只能做单键冒烟，不能证明物理组合、预按时长和多键同时上报正确。

## 12. 验收标准

| 编号 | 通过条件 |
|---|---|
| A1 | Gradle wrapper 可构建；APK 可安装、启用并切换为系统 IME；无 INTERNET 权限 |
| A2 | G99 上候选栏可见且不出现整块软键盘或全屏编辑；布局可读可点 |
| A3 | Minimal 下 `bs Space` 输出 `阿`；四码不自动提交；无候选可继续输入，Enter 原样提交 |
| A4 | Space/Enter/Backspace 逐状态符合第 6 节；当前页首选规则正确 |
| A5 | 全部 Z 字符映射保持原样；Z 短按/长按/Fn、连续输入和释放顺序无泄漏 |
| A6 | X 单键仍正确输出 x/X；阈值前七组组合全部按普通字母处理 |
| A7 | 阈值后 X+A/C/V 只执行一次全选/复制/粘贴；失败时不泄漏字母或重复动作 |
| A8 | X+J/L/K/I 方向正确，首次一步、长按重复、松开停止；记录不兼容编辑器 |
| A9 | 五笔缓冲区非空时禁止 X 层；空缓冲区在五笔和 EN 中均可使用 |
| A10 | Z+X 始终为 `(`；Z/X 不嵌套；焦点切换、取消和服务销毁不残留状态 |
| A11 | 三项时长与 X 开关可保存、即时用于下一次按压、恢复默认；非法值被夹紧 |
| A12 | 候选动态分页、翻页、触摸选择、Fn 提示恢复和窄屏超长候选正确 |
| A13 | 词库导入、导出、编辑、重载和失败回滚正确；`zzm,,`、BOM、坏行、重复编码正确 |
| A14 | 空词库可运行；升级 APK 不覆盖活动词库；密码字段不在界面或日志泄漏正文 |
| A15 | 单元测试覆盖 Z/X 状态边界、repeat、反向释放、缓冲区门槛、词库解析和分页 |

未连接 G99 的项目必须把 G99 项标记为“待实测”，不能写成通过。旧 Android 11 Passport 只记录冒烟结果，不为适配旧机而破坏 Android 16 主路径。

## 13. 第一版明确不做

- 云候选、网络服务、广告、账号、遥测、AI 预测、自动学习、词频排序。
- 拼音混输、万能 Z、反查、自动纠错、联想补全、四码自动上屏。
- 多词库、词库合并优先级、词库商城或数据库式管理器。
- 大型软键盘、皮肤主题、动画、语音、手写、剪贴板面板、表情面板。
- 数字/字母选候选、滑动翻页、Passport 电容手势。
- Z/X 层锁定、双击锁定、宏、任意键重映射、组合嵌套。
- 剪切快捷键；本版 X 层只实现用户确定的全选、复制、粘贴和四向移动。
- 中英文标点自动转换、智能引号、Root hook、驱动或系统键位文件修改。
- 为旧 Android 11 测试机做超出基础可用范围的专项兼容。

## 14. Git、版本号与交付记录

当前工作目录已初始化 Git，0.1.0 基线与功能分支均已建立。后续不得靠覆盖同名 APK 或 ZIP 保存历史。

1. 0.1.0 源码已完成 `clean lintDebug testDebugUnitTest assembleDebug`，首次提交及标签 `v0.1.0` 已建立。
2. 本规格在 `feature/x-function-layer` 分支实现；阈值设置、X 状态机、编辑动作、光标移动和测试纳入版本记录。
3. 0.2.0 完成验证后合并，并打带说明标签 `v0.2.0`；后续 `versionCode` 必须继续单调增加。
4. 每个发布版本更新 `CHANGELOG.md`，至少记录 Added、Changed、Fixed、Validation 和已知限制。
5. 交付物带版本号且不覆盖旧文件，例如 `PassportWubi86-v0.2.0-debug.apk`、`PassportWubi86-v0.2.0-source.zip`。
6. 规格文档独立使用三段版本号；每次规则冻结保存一份带版本号的 Markdown，并在最新版顶部声明对应的应用版本。

预发布阶段使用 `0.x.y`：新增兼容功能提升次版本，如 0.1.0 → 0.2.0；不改变需求的修复提升补丁版本，如 0.2.0 → 0.2.1。Git 提交不得包含 `.gradle/`、`build/`、本机 SDK 路径、日志或用户活动词库。

## 15. 规格变更记录

| 规格版本 | 状态 | 主要变化 |
|---|---|---|
| 1.0.0 | 历史基线 | 极简 IME、Z 数字符号层、候选、单一词库规则 |
| 1.1.0 | 已替代 | 曾讨论用 Z+A/C/V/X 直接执行编辑命令并替换部分符号 |
| 1.2.0 | 当前冻结 | 恢复完整 Z 符号层；新增带 250 ms 预按和空缓冲保护的 X 编辑层；增加按键手感设置与版本管理规则 |

项目已建立 Git 0.1.0 基线，并在 `feature/x-function-layer` 分支实现 0.2.0。任何改变 X 预按门槛、缓冲区限制、固定映射或 Z 原符号层的决定，都必须先提升规格版本并写入变更记录。
