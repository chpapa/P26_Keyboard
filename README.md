# P26_Keyboard

**简体中文** · [English](docs/README.en.md) · [日本語](docs/README.ja.md) · [한국어](docs/README.ko.md) · [繁體中文（香港）](docs/README.zh-HK.md)

为 **Zinwa P26 实体键盘**做的离线 Android 输入法。屏幕底部只显示一行候选，主要操作由实体键完成。

[下载 APK](https://github.com/coffeemirror/P26_Keyboard/releases/latest) · [更新记录](CHANGELOG.md)

## 输入方式

| 设置语言 | 可用输入 | 常用操作 |
| --- | --- | --- |
| 简体中文 | 五笔 86、英文 | 四码也可继续输入。空格选当前页首项，回车提交原始编码 |
| English | 英文 | 离线补全和拼写建议。点选候选替换当前单词 |
| 日本語 | 日语、英文 | 罗马字 `nihon` → `日本`。空格选候选，回车提交假名 |
| 한국어 | 韩语、英文 | 两式键盘 `dkssud` → `안녕`。空格提交并加空格，回车只提交 |
| 繁體中文（香港） | 速成、英文 | 连续输入 `ofvdrfhello`，点候选或 `Z + Q…O` 选 `你好嗎hello`。空格和回车把字母作为英文原样提交。详见[说明](docs/README.zh-HK.md) |

在设置页右上角点地球图标切换语言。中文、日语和韩语配置可用 `Z + Space` 在本语与英文间切换。

## 实体键盘

| 按键 | 用途 |
| --- | --- |
| 长按字母 | 五笔和英文可输入大写，韩语可输入双辅音 |
| 按住 `Z` 再按字母 | 输入数字或符号。每个键可自定义字符、表情或短文本 |
| `Z + Enter` | 换行 |
| 无待选编码时预按 `X`，再按 `A / C / V` | 全选、复制、粘贴 |
| 无待选编码时预按 `X`，再按 `J / L / K / I` | 光标左、右、下、上 |

五笔候选按实际宽度排版，并提示继续输入的字母。英文内置约 **30,000 词**，可单独开启下一词联想、空格纠错、选词后加空格、句首大写和双空格句号。设置按用途分块，提供浅色、深色、跟随系统和两个输入测试框。

## 词库

在「词库」中选条目即可导入、导出、分页编辑或重载。导入时先校验 UTF-8 文本，再替换当前词库。

| 词库 | 每行格式 | 示例 |
| --- | --- | --- |
| 五笔 86 | `编码,候选1,候选2` | `gggg,琵琶` |
| 英文单词 | 一个小写单词 | `keyboard` |
| 英文下一词 | 前词和候选用 Tab 分隔 | `thank → you` |
| 日语 | `平假名读音,候选1,候选2` | `にほん,日本,二本` |
| 韩语 | `韩文读音,候选1,候选2` | `안녕,안녕하세요` |

日语按词转换，日语和韩语附小型入门词库。速成数据为只读，随应用更新。全部数据来源见 [第三方数据](THIRD_PARTY.md)。

## 安装与构建

1. 在 [GitHub Releases](https://github.com/coffeemirror/P26_Keyboard/releases/latest) 下载 `.apk`，在手机上安装并打开 **P26_Keyboard**。
2. 在「系统设置」卡片中启用本输入法，然后选为当前输入法。

本地构建使用 JDK 21 和 Android SDK 36。在 Windows 项目根目录运行 `.\gradlew.bat testDebugUnitTest assembleDebug`。调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。实机记录见 [按键验证笔记](docs/device-keymap.md)。
