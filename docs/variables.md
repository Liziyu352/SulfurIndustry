# 配置与数据约定

本文是跨模块共享数据的唯一权威表：改任何一处键名/类型，先同步这里与 `core/ItemKeys.java`、`core/ConfigManager.java`。

## 配置键（config.yml）

| 键 | 默认值 | 含义 |
|---|---|---|
| `world.gen-enabled` | true | 是否启用硫磺矿脉生成 |
| `world.chunk-chance` | 0.30 | 每个新区块尝试生成矿脉的概率 |
| `world.veins-per-chunk` | 2 | 每次尝试生成的矿脉数 |
| `world.vein-size` | 6 | 每条矿脉的方块数上限 |
| `world.pool-chance` | 0.30 | 硫磺池生成概率 |
| `acid.rain-threshold` | 25 | 区块污染达标阈值，下一场雨变酸雨 |
| `acid.safe-zones` | [] | 安全区：`{world, cx, cz, radius}`（Chebyshev 距离） |
| `corrosion.drop-lifetime-seconds` | 30 | 掉落物在酸池中消失所需时间 |
| `corrosion.armor-dps` | 2 | 站在硫酸中每秒扣的装备耐久 |
| `combat.acid-bottle-damage` | 5 | 硫酸瓶伤害 |
| `combat.h2s-bottle-damage` | 6 | 氢硫酸瓶伤害 |
| `combat.acid-fog-radius` | 4 | 酸雾弹作用半径 |
| `combat.acid-fog-duration-ticks` | 100 | 酸雾持续 tick |
| `brewing.h2s-cauldron-evaporate-seconds` | 300 | H2S 在炼药锅中挥发为水的时间 |
| `brewing.h2s-inventory-evaporate-seconds` | 60 | H2S 在背包中挥发为水瓶的时间 |

## PDC 键（namespace `sulfurindustry`，core/ItemKeys.java）

| 键 | 类型 | 载体 | 写入方 | 读取方 |
|---|---|---|---|---|
| `custom_item` | STRING | 物品 Meta / TNT 实体 | ItemFactory（构造时）combat（点燃的 TNT） | 全部（物品身份唯一判据） |
| `thrown_chemical` | STRING | 投掷药水实体 | chem | chem（命中结算） |
| `block_coated` | **BYTE=1** | TileState PDC | gild（镀铜放置） | chem / weather（腐蚀跳过） |
| `gilded` | **BYTE=1** | 物品 Meta | gild（铁砧镀金） | CorrosionRules.isAcidImmune、gild（封锁修复） |
| `acid_fog_started` | BYTE | TNT 实体 | combat（酸雾弹防重） | combat |
| `h2s_last_check` | STRING（epoch ms） | 物品 Meta | chem（首次扫描到时写，不续期） | chem（背包挥发计时） |

> 类型约定教训：涂层键曾出现 STRING 与 BYTE 两种读取，已统一 **BYTE**；新增共享键必须先在此表登记类型与读写方。

## 污染事件（PollutionTracker.add，每事件 +1）

| source | 触发点 | 所在模块 |
|---|---|---|
| `brew-sulfurous` | 酿造结算产出亚硫酸瓶（未环保，逐瓶计） | brewing |
| `oxidize` | 亚硫酸锅随机氧化成功（未环保） | brewing |
| `smelt-mercury` | 丹砂桶烧出汞瓶（未环保） | brewing |
| `high-explosion` | 高爆 TNT 爆炸 | combat |
| `acid-fog` | 酸雾弹起雾 | combat |
| `h2s-throw` | 氢硫酸瓶命中 | chem |

环保路径：酿造/氧化/烧汞下方漏斗内有水桶 → 水桶变亚硫酸桶吸收产物，该次不计污染。区块污染达 `acid.rain-threshold` 后天气转雨即酸雨；雨停时 `set(key,0)` 清零。

## 持久化文件（plugins/SulfurIndustry/）

| 文件 | 写入方 | 内容 |
|---|---|---|
| `blockstore.json` | CustomBlockStore | 自定义方块登记（坐标 → CustomItem） |
| `cauldrons.json` | CauldronStore | 炼药锅状态（key `worldUUID;x;y;z` → State/progress/timestamp） |
| `pollution.json` | PollutionTracker | 区块污染值（key `worldUUID;cx;cz`） |

## 炼药锅状态分工（CauldronStore.State）

| State | 管理模块 | progress 语义 | timestamp 语义 |
|---|---|---|---|
| `H2S` | chem | 无用 | 装锅时刻（ms），挥发计时依据 |
| `SULFUROUS` | brewing | 已氧化瓶数 0..3 | 未用 |
| `SULFURIC` | brewing | 剩余可取瓶数 | 未用 |
| `MERCURY` | brewing | 无用 | 未用 |
| `COPPER_AMALGAM` | brewing | 无用 | 未用；可反复取用 |

## 区块键格式

- 方块/锅定位：`worldUUID;x;y;z`（`CauldronStore.keyOf`）
- 污染定位：`worldUUID;cx;cz`（`PollutionTracker.keyOf`），解析回 Chunk 时先判 `world.isChunkLoaded` 再取区块，避免同步加载。