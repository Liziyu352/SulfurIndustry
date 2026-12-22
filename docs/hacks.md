# 实现取舍与 hack 记录

每处绕开原版/事件模型限制的手段、原因与代价。源码内有就近注释，此处按模块汇总；改行为先核对本文是否需要同步。

## world（生成与生态）

- **ChunkLoadEvent 替代 BlockPopulator**：运行时无法给已加载世界挂 populator；自定义 ChunkGenerator 会接管整个世界生成器，与其它地形插件冲突。代价：仅对新加载区块生效；用 `processed` Set（会话内防重）+ `hasCustomBlocks`（重启防重）双重去重；非主线程触发时切主线程并复查区块仍加载。
- **矿脉不探测真实洞穴**：直接在 Y 40~55 石层挖替换，只替换 STONE 避免覆盖洞穴空气/水；省一次扫描，代价是矿脉可能在完全封闭的石层里（挖矿才有意义）。
- **区块加载判定**：`PollutionTracker.chunkOf` 内部 `getChunkAt` 会顺带同步加载区块，weather 在解析前先判 `isChunkLoaded`。

## chem / brewing（化工链）

- **酸池仅内存**：Map 不落盘，重启丢失未耗尽酸池（类注释写明持久化方向：照抄 CauldronStore）；同位置再倒酸覆盖重置次数。
- **H2S 背包挥发计时**：物品 PDC 记首次扫描时间且不续期；只扫背包 0..35 + 副手——进箱子/潜影盒天然停表（这正是玩法设计：逼玩家管理物流）。损坏时间戳按「刚发现」重写防永不挥发。
- **毒水/酸池扫描范围**：每 20 tick 以在线玩家为中心扫 2 格毒水、4 格内生物；酸池只腐蚀 3x3x3 内第一个可腐蚀方块——无玩家不扫全服实体，性能换覆盖面。
- **酿造轮询而非事件**：Paper 1.20.4 无酿造完成事件，40 tick 轮询酿造台（只轮询玩家打开过的，watched 集合缓慢增长已注释）；160 tick 结算，区块未加载冻结计时。不查烈焰粉燃料。
- **手搓 FurnaceRecipe**：丹砂烧汞用 `ExactChoice(CINNABAR_BUCKET)` + FurnaceSmeltEvent 补粒子与污染，ExactChoice 避免普通桶误配。
- **环保漏斗语义统一**：酿造/氧化/烧汞三类都按「正下方漏斗水桶 → 亚硫酸桶」结算；漏斗满时产物掉在漏斗处。
- **投掷物取消后 remove()**：PotionSplashEvent 取消不消失实体，手动移除防残留。

## combat（爆炸物）

- **PrepareItemCraftEvent 手搓合成**：自定义物品只能靠 PDC 区分，Recipe 的 Material 匹配会把普通火药/黄染料误判；要求 3x3 且九格无堆叠，不支持 shift 批量，合成书不显示。十字为普通火药的原版 TNT 不干预。
- **TNT 身份用实体 PDC**：点燃后方块已 AIR 不可查，EntitySpawnEvent 时查登记表写实体 PDC 并 unmark；带两道防呆（事件取消/方块非 TNT 时只清理不标记）防普通 TNT 误认。
- **高爆 TNT 翻倍在 ExplosionPrimeEvent**：Paper 1.20.4 字节码确认 `EntityExplodeEvent` 无 setRadius 且实体伤害在事件前已结算；prime 期 `setRadius(getRadius()*2)`（4→8）是唯一可行点。
- **酸雾弹取消原版爆炸**：字节码确认 `Explosion.explode()` 开头 `radius<0.1f` 直接 return（不会触发 EntityExplodeEvent），cancel 只拦方块破坏拦不住伤害；改在 prime 期 setCancelled + 起雾 + 实体 PDC `acid_fog_started` 防重；EntityExplodeEvent 留兜底分支。
- **酸雾列表仅内存**：重启丢未结算酸雾，已注释。
- **依赖注意**：高爆 TNT 的污染/酸雾/粒子走 EntityExplodeEvent，若服务端开 `tnt-explosion-no-block-damage` 或 blockInteraction=KEEP 该事件不触发（翻倍仍在 prime 生效）。

## gild（镀金与涂层）

- **铁砧拦截 PrepareAnvilEvent**：镀金/洗镀/封锁都在 prepare 期 setResult；`setRepairCost` try-catch（部分实现可能抛 RuntimeException）；已镀金物品任何非汞/非金汞齐输入（含改名）均清结果防 lore 叠加。铁砧取件的材料扣除依赖服务端取件处理器，需实机验证。
- **镀铜走 drop-replace**：可腐蚀方块物品丢在铜汞齐锅 2 格内 → cancel + 移除 + 原位掉重建 ItemStack（整组共享涂层）；不保留源 meta（可腐蚀方块均为纯方块）。已有涂层的掉落物不重复镀。
- **涂层只存 TileState**：草方块等非 TileState 无法挂 PDC，放置后涂层丢失（原版方块无存储位，写进注释）。
- **PrepareItemEnchantEvent 在 org.bukkit.event.enchantment** 包（不是 inventory），磨石用 PrepareGrindstoneEvent 双物品判 null。

## weather（酸雨）

- **腐蚀随机采样**：每酸雨 tick 每区块随机 8 列自上而下腐蚀首个非 AIR 方块——近似「暴露方块」而非全块扫描（16x16x256 全扫每 100 tick 一区块不可承受）。代价：被埋住的方块暂时安全。
- **跨世界清零**：雨停时按规格对所有 eligible key 清零；多世界天气不同时可能误清另一世界刚达标的区块（已知取舍，留注释）。
- **酸雨 debuff 不查全套抗酸**：按规格原文未加 hasFullAcidProtection 判定；如需免疫一行可加。