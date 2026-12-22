# Bugs 修复记录（1.0.0）

每条：现象 → 根因因果链 → 修法 → 钉住它的验证。除最后一项外均为编译期发现（javac 全量门禁）。

## 1. CustomBlockStore 找不到符号 Block

- 现象：`javac` 报 `cannot find symbol: class Block`。
- 根因：`import org.bukkit.Block` —— Block 在 `org.bukkit.block` 包。
- 修法：改 `import org.bukkit.block.Block`。
- 验证：全量 javac 通过。

## 2. PollutionTracker 缺 import java.util.UUID

- 现象：`cannot find symbol: class UUID`。
- 根因：区块键含 worldUUID，代码用了 UUID 但没 import。
- 修法：补 `import java.util.UUID`。
- 验证：全量 javac 通过。

## 3. 子包类引用主包类缺 import（通用坑）

- 现象：ItemFactory/SulfurCommand/SulfurModule 三文件报「找不到符号 SulfurIndustry」。
- 根因：Java 中子包不是主包的一部分——`net.liziyu352.sulfurindustry.core` 引用主包 `SulfurIndustry` 不在同一包内，必须显式 import。
- 修法：三文件补 `import net.liziyu352.sulfurindustry.SulfurIndustry`。
- 验证：全量 javac 通过。

## 4. ConfigManager 通配符泛型编译错

- 现象：`List<Map<?,?>>` 循环内 `getOrDefault("cx", 0)` 报 int 无法转 capture#?。
- 根因：capture#? 不是 Object，int 自动装箱目标是 ? 的上界，无法直接匹配。
- 修法：抽 `asInt(Object)` helper（Number→intValue，否则 parseInt）。
- 验证：全量 javac 通过。

## 5. Damageable 导入错包

- 现象：找不到 DamageableMeta。
- 根因：Paper 1.20.4 接口是 `org.bukkit.inventory.meta.Damageable`（无 DamageableMeta）。
- 修法：改用 `org.bukkit.inventory.meta.Damageable`。
- 验证：全量 javac 通过。

## 6. 涂层 PDC 类型跨模块不一致（integrate 期发现）

- 现象：gild 写 `BLOCK_COATED` BYTE=1，WeatherModule.java:150 读 STRING——涂层方块对酸雨不免疫（静默失效）。
- 根因：core/ItemKeys.java 旧注释写字符串语义（值恒为 "coated"），任务规格要求 BYTE，不同 agent 按不同文档实现。
- 修法：统一 BYTE=1（gild/chem 读取已是 BYTE，改 WeatherModule 一处），docs/variables.md PDC 表钉住类型与读写方。
- 验证：grep 全仓 `BLOCK_COATED` 仅剩 BYTE；weather 包重编译通过。后续新增共享 PDC 键必须先登记 variables.md。

## 7. EntityExplodeEvent 无 setRadius（API 误解）

- 现象：combat 任务书按 EntityExplodeEvent.setRadius 写，编译失败。
- 根因：Paper 1.20.4 该事件无 setRadius，且实体伤害在事件触发前已结算。
- 修法：高爆 TNT 翻倍移至 ExplosionPrimeEvent（radius 4→8）；酸雾弹取消原版爆炸同理改 prime 期（Explosion.explode 半径 <0.1 直接 return，根本不触发 ExplodeEvent），ExplodeEvent 保留兜底分支。
- 验证：combat 包编译通过；Paper 字节码核对（Explosion.explode 开头 `radius < 0.1f` return）。

## 8. PrepareItemEnchantEvent 包位置

- 现象：按任务书 import org.bukkit.event.inventory.PrepareItemEnchantEvent 失败。
- 根因：实际在 `org.bukkit.event.enchantment`。
- 修法：改正 import（gild 已按正确包实现）。
- 验证：gild 包编译通过。