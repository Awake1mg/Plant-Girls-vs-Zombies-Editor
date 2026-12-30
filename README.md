# 植物娘大战僵尸存档修改器

**PGVZ Editor** 是面向《植物娘大战僵尸》的非官方存档与实时阵容编辑工具，提供 Windows 桌面版和 Android 移植版。项目以本地处理为主：存档先解析、校验，再由用户明确选择导出副本或备份后覆盖；实时功能只针对正在运行的游戏会话。

> 当前源码版本：**v0.0.4（双端构建验证中）**；当前可下载的稳定版仍为 **v0.0.3**。请从 [GitHub Releases](https://github.com/Awake1mg/Plant-Girls-vs-Zombies-Editor/releases) 下载稳定版。源码版本更新不代表安装包已发布；以 Release 附件和版本说明为准。

<p align="center">
  <img src="docs/ui-preview-live.png" width="49%" alt="Windows 桌面版阵容编辑器预览">
  <img src="docs/android-preview-live.png" width="49%" alt="Android 版实时编辑页面预览">
</p>

> **v0.0.4 源码改动**：桌面版加入适配较小屏幕的滚动页面和较低的窗口最小尺寸；Windows 与 Android 构建现在统一读取根目录 `VERSION`。双端安装包正在由 GitHub Actions 构建，尚未替换 v0.0.3 稳定版附件。

## 下载

| 平台 | 文件 | 说明 |
| --- | --- | --- |
| Windows x64 | `pgvz-editor.exe` | 单文件桌面版 |
| Windows x64 | `pgvz-editor-windows-x64.zip` | 便携包；遇到单文件临时解压受限时优先使用 |
| Android | `pgvz-editor-android-0.0.3.apk` | 横屏 Android 移植版 |

[查看所有版本与下载附件](https://github.com/Awake1mg/Plant-Girls-vs-Zombies-Editor/releases)

## 功能概览

### Windows 桌面版
- 读取并编辑旧版、新版玩家档案；显示结构校验、文件大小与 SHA-256。
- 修改玩家名称、金币、冒险进度、击杀数、游玩时间、解锁计数、模式开关和植物图鉴。
- 创建已登记的独立存档槽，或导出独立 `.dat` 副本。
- 实时阵容编辑：自动发现已加载本工具钩子的游戏会话，编辑 10 个卡槽与模仿者目标。
- 实时开关：紫卡/升级卡免前置、无限阳光、南瓜壳自动加梯、整行复制。
- 批量种植整行/整列，自定义生成僵尸或清除僵尸；支持在游戏主线程执行对象修改。

### Android 移植版
- 横屏离线存档编辑、校验、导出副本与备份覆盖。
- 通过本机游戏包自带的 IronPython 调试服务进行实时连接；不需要 root 或 ptrace。
- 支持实时阳光与卡槽修改，并提供悬浮修改窗。后续 v0.0.3 Release 更新补齐了更多阵容工具；请以该 Release 最终说明为准。
- 实时能力依赖目标游戏版本内置的调试服务和对象字段，不能保证适用于所有游戏版本。

## 使用前须知

1. **先备份游戏存档。** 推荐先用“导出副本”测试；只有确认目标文件正确后，才使用直接覆盖。
2. 直接覆盖要求游戏完全退出、目标为游戏目录中已登记的玩家存档，且磁盘文件自载入后没有被其他程序修改。
3. 直接覆盖前会列出改动并备份原文件及索引；玩家名称不能与直接覆盖同时修改。需要改名时请创建独立存档槽。
4. 实时修改只影响当前运行会话；除明确执行“保存当前阵容到游戏存档”外，不会由编辑器主动写入玩家存档。游戏自身仍可能自动保存。
5. Windows 钩子和 Android 调试服务依赖游戏版本。特殊关卡、特殊出卡模式及个别对象尚未穷尽验证，建议从简单关卡开始。
6. Windows 单文件版可能需要在可写目录运行；如临时解压受限，请使用 ZIP 便携包。

## Windows 从源码运行与构建

需要 Python 3.10+（建议使用当前受支持版本）和 Windows。

```powershell
python -m pip install pyinstaller
python -m unittest discover -s tests -p "test_*.py" -v
.\build.ps1
python save_editor_gui.py
```

构建脚本会打包 Python 源码、界面资源和预构建的 .NET 游戏钩子。最终用户运行预构建版不需要单独安装 Python 或 .NET。第三方组件声明见 [THIRD-PARTY-NOTICES](docs/THIRD-PARTY-NOTICES.txt)。

## Android 从源码构建

Android 工程位于 `android/`，使用 Java 与 Android 系统框架。需要 JDK 17+、Android SDK Platform 35 和 Build Tools 35.0.1。构建脚本自动读取根目录 `VERSION`，同步 APK 文件名、versionName 与 versionCode。

```powershell
cd android
.\build.ps1 -SdkRoot "D:\android-sdk" -SigningProperties "D:\path\to\signing.properties"
```

签名配置只保存在本地构建机，不要提交 `signing.properties`、密钥库或密码。仅用于本地测试时可使用 `-Unsigned`。

## 双端自动构建

`.github/workflows/build-both.yml` 会在推送到 `main` 后分别构建 Windows x64 EXE/ZIP 和 Android APK，并运行 Windows 公开测试。Actions 构建产物暂存 14 天，可在 [Actions](https://github.com/Awake1mg/Plant-Girls-vs-Zombies-Editor/actions) 对应运行记录的 Artifacts 中下载。Android CI 使用临时测试签名密钥，**仅供全新安装测试，不可覆盖安装正式版**；正式发布必须使用原 Android 发布密钥重新签名。

## 测试与验证

Windows 公开测试：

```powershell
python -m unittest discover -s tests -p "test_*.py" -v
```

当前 v0.0.3 的记录：
- Windows：公开自包含测试 9 项通过；部分实时功能仍需在真实对局中逐项验证。
- Android：解析器 49 项断言通过；实机离线编辑、导出/覆盖和部分实时功能有记录。
- 详细记录：[Windows 测试结果](docs/test-results.txt)、[Android 测试结果](docs/android-test-results.txt)。

## 版本说明

历史版本的独立说明已归档到 [docs/releases](docs/releases/)：
- [v0.0.1](docs/releases/v0.0.1.md)
- [v0.0.2](docs/releases/v0.0.2.md)
- [v0.0.3](docs/releases/v0.0.3.md)

## 免责声明

本工具为非官方粉丝作品，与游戏开发商及发行商无关。修改存档或运行时数据可能导致进度异常；请自行备份并承担测试风险。仓库测试使用合成存档，不收集或上传玩家存档。
