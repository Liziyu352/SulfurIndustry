# Changelog

## 1.0.0 - 2026-12-22

硫磺化工系统首个 major 版本：硫磺洞穴生成、硫酸/H2S 化工链、汞齐镀金、爆炸物、污染酸雨，SMP「化工流」玩法全链路。

### Added

- **core**：16 种自定义物品（ItemFactory + PDC 身份）、自定义方块登记（blockstore.json）、污染追踪（pollution.json）、炼药锅状态机（cauldrons.json）、腐蚀规则（CorrosionRules）、`/sulfur` 命令（give/pollution/reload）。
- **world**：ChunkLoadEvent 矿脉生成（Y40~55，硫磺块 80% / 丹砂矿 20%）、硫磺池（强力硫磺+毒水）、区块禁刷怪、牧师村民收购硫磺粉/售丹砂桶。
- **chem**：酸池（倾倒/腐蚀方块/腐蚀掉落物与装备）、硫磺池毒水 debuff、H2S 水桶/瓶收集（铁桶装会消失）、H2S 锅与背包挥发计时、投掷物结算。
- **brewing**：硫磺粉酿亚硫酸、锅随机氧化成硫酸、金锭→金汞齐/铜锭→铜汞齐、丹砂桶烧汞瓶、漏斗环保（水桶吸收产物，免计污染）。
- **combat**：手搓合成（高爆炸药/高爆 TNT/酸雾弹）、TNT 实体 PDC 身份标记、高爆 TNT 威力 2 倍+SO2 酸雾 debuff、酸雾弹（不破坏地形，半径 4 酸雾）。
- **gild**：铁砧镀金（免疫酸/不可修不可附魔）、汞瓶洗镀恢复、附魔台/磨石/铁砧封锁、铜汞齐镀铜涂层（抗酸腐蚀，不防生锈）。
- **weather**：污染监听达标提示、酸雨（腐蚀暴露方块+区块内玩家 debuff）、安全区（acid.safe-zones）、雨停污染清零。
- **docs**：README、docs/variables.md（配置/PDC/污染/持久化契约总表）、docs/hacks.md（全部实现取舍）。

### Fixed

见 [changelog/bugs.md](changelog/bugs.md)（编译期契约修复 8 项，每项含现象→根因→修法）。

### Docs

- docs/variables.md 明确 `block_coated`/`gilded` 统一 **BYTE=1**（曾出现 STRING 读取歧义，已修）。

### Tests

- 全量 javac（24 文件）+ `mvn package` 通过，产物 target/SulfurIndustry-1.0-SNAPSHOT.jar（36 class）。
- cleanroom 测试：全新目录构建 + Paper 1.20.4 实机启动验证（见 changelog/cleanroom.md）。
- 已知未覆盖：镀金/洗镀铁砧取件、酸雨跨区块结算、H2S 挥发计时等运行时行为待测试服实机回归。