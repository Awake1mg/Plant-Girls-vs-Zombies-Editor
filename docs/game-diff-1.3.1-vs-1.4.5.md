# 游戏 1.3.1 → 1.4.5 对比笔记

对比对象：

- 旧版：1.3.1，`Lawn.dll` 3,575,808 字节，SHA-256 `e280344d3a81308e7a3407c1431ad91fd0e4b8b926f3a67357df26bff79173a5`
- 新版：1.4.5-alpha（窗口标题 1.4.5），`Lawn.dll` 3,715,072 字节，SHA-256 `e30426d3ebd9d8ff376d8daf18fbc45b0d7343b750c069ba4c15c3acbdb8df14`
- 证据：两个 `Lawn.dll` 的 .NET 元数据、随附的便携 PDB、方法 IL，以及旧版 16 / 新版 21 的真实存档字节结构。
- 新版 `Lawn.exe`：77,365,489 字节，SHA-256 `a1a674e42f86919e35dc6de64386e0669eab21122bfcfd5193152d33d2de5a89`。

## 玩家能直接看到的变化

- 新模式 **CornRoulette / 玉米轮盘**：`GameMode.CornRoulette=151`、`CornRouletteEndless=152`。新版 `Challenge` 增加了 29 个玉米轮盘方法（发牌、AI、偷牌、出弹、结算等）和 3 个相关字段。
- 新版增加了 6 个轮盘道具的 `SeedType`：Watercan、Chocolate、Fertilizer、Magnifier、CrazyDave、WhiteChocolate（值 72–77）。原来跟随在后面的 Zombie 卡面枚举整体顺延 6 位，例如 `ZombieNormal` 72→78、`ZombieImp` 86→92。**普通植物 0–64 和 ZombieType 0–39 的数值没有变化**。
- 新增 **经典选卡界面 / 经典卡面绘制**：`mClassicSeedChooser` 设置，`SeedPacket.DrawClassicSeedPacket`、`DrawClassicSeed`、`GetSeedPacketName`、`HasPlantGirlClassicSeedPacket` 等。
- 新增**站内信件 / 邮件与更新提示**：`MailScreen`、`LocalMail`、`LocalMailbox`，玩家字段 `mMail`；同时增加 `mCoinAutoCollect`（自动收集）与 `mHighestAppVersionNumber`（最高版本）。
- UI/输入细节：棋盘新增格子聚焦、玉米轮盘按钮及相关字段；设置面板新增自动收集、后台运行、格子聚焦相关控件；LawnApp 新增版本文本与更新检查任务。
- 核心战斗实体 `Plant`、`Zombie`、`GridItem` 的成员列表没变；`ZombieType`、原版植物 0–64 的枚举值、原有关卡和卡组字段保留。上述是成员/IL 证据，不代表逐项玩法数值都已验证。

## 存档格式：player v16 → v21

样本对比（旧快照与新游戏第一次写出的实际 profile）：

| 项目 | 1.3.1 | 1.4.5 |
|---|---:|---:|
| `userN.dat` 版本 | 16 | 21 |
| 大小 | 22,537 字节 | 24,266 字节 |
| 枚举名称表 | 7 张：`[174, 8, 2, 19, 4, 5, 5]` | 9 张：前 7 张数量为 `[180, 8, 2, 19, 4, 5, 5]`，另加 `CoinType` 29 项与 `MailType` 9 项 |
| `mSaveStateAppVersionNumber` | `PGvZ 1.3.1` | `PGvZ 1.4.5` |

新增或插入的序列化内容：

1. `mClassicSeedChooser`：bool，位于 `mAdventureModeHard` 之后、`mLastSeenMoreGames` 之前（字段带版本 18 标记）。
2. `mCoinAutoCollect`：bool，位于在线挑战记录之后（版本 17 标记）。
3. `mHighestAppVersionNumber`：UTF-16 字符串，位于 `mCoinAutoCollect` 后（版本 20 标记）。
4. `mMail`：`List<LocalMail>`，位于文件末尾、最终校验 `777` 之前（版本 20 标记）。每封信序列化邮件类型、原始 JSON 文本、`mDeleteOnlyAfterRead`、`mSeen`、`mReadOrder`，以及奖励列表；每份奖励含 CoinType、数量、是否已领取。

新版真实 profile 的尾部验证到 8 封邮件；第 8 封包含 3 份奖励，之后正好是最终校验 `777` 且文件无多余字节。旧版 v16 文件仍按旧分支解析。卡牌组 `mCardGroup[5][10]` 和 `CardInfo(mSeedType,mImitater)` 的布局没有改变，因此存档里的阵容可以保留/继续编辑。

## 本工具对应更新

- `save_format.py` 同时支持 v16 与 v21；默认仍按输入版本选择布局，新增字段参与完整回读校验，原字段编辑仍可用。
- 新版 live hook 的反射依赖字段/方法在 1.4.5 元数据中仍存在；实测旧 hook 的 MonoMod 主线程跳板可挂接到 1.4.5 并持续读到在线关卡状态。
- v0.0.2 新增 **保存当前阵容到游戏存档**：把当前 `mSeedBank` 的卡牌（含模仿者目标）写入 `mCardGroup[0]`，随后调用游戏自身的 `WriteCurrentUserConfig → SaveDetails`，让游戏把自己当前的 1.4.5/v21 存档写到磁盘。传送带/特殊出卡关卡会拒绝保存，避免把临时传送带卡误存为卡组。
- 该保存动作只更新普通卡槽对应的第 1 个卡组；不会改动其余四个预设卡组。保存前由编辑器把 `users.dat`、`userN.dat` 等玩家文件复制到 `backups\<时间戳>\`。测试只核对了写入映射、回档备份与 v21 字节结构，没有在用户的真实进行中对局里强制点保存写盘。
