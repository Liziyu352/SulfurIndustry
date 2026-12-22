# Robust（站得住的工程决策）1.0.0

看起来取巧、实际有依据的规格与工程决策，写清依据与验证方式。

## 1. 物品身份唯一判据走单一 PDC 键

16 种自定义物品全部以 `sulfurindustry:custom_item` PDC 字符串判定身份，Material 基底（如 YELLOW_DYE/TNT）仅作展示——任何物品外观冲突（火药 vs 高爆炸药、普通 TNT vs 高爆 TNT）都不会误判。验证：全仓身份判断无一处直接用 Material 等值（grep 无 `== Material.GUNPOWDER` 类判定参与身份逻辑）。

## 2. 炼药锅状态机集中管理、按状态分工

五个锅状态全部收在 CauldronStore（含持久化 cauldrons.json），chem 只管 H2S、brewing 管其余四态——两个模块在同一方块上监听同类事件却互不重叠、互不写对方的键。验证：grep 双方只处理各自 State 分支；integrate 后编译一次通过。

## 3. 腐蚀规则单点收口

corrodeResult/isAcidImmune/涂层判定全在 CorrosionRules；chem（酸池）、weather（酸雨）两个腐蚀方都先查同一涂层键再查规则。gild 写入方与读取方的类型契约钉在 docs/variables.md。验证：涂布类型冲突（bug #6）正是靠这张表一次排查到一行修复。

## 4. API 签名先核对再写码

Paper 1.20.4 存疑 API 均经 javap/字节码核对后再用：AnvilInventory.setRepairCost、GrindstoneInventory.getUpperItem、Explosion.explode 半径短路。两次「任务书预设 API 不存在」的雷（EntityExplodeEvent.setRadius、PrepareItemEnchantEvent 包名）都在编译期暴露而非运行期。验证：changelog/bugs.md #7 #8。

## 5. 并行模块开发的编译隔离

四个模块 agent 各用独立 javac 输出目录（/tmp/si-<mod>）+ target/cp.txt 依赖清单编译验证，互不踩 mvn 的 target；最终 integrate 一次全量编译通过——隔离策略有效。

## 6. 事件防呆双写

TNT 身份标记、镀金铁砧、酸雾弹等关键路径都有兜底分支（事件取消时只清理、方块非 TNT 只清登记、ExplodeEvent 兜底起雾）。验证：源码就近注释与 docs/hacks.md 对应条目。