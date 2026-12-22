package net.liziyu352.sulfurindustry.chem;

import net.kyori.adventure.text.Component;
import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.CauldronStore;
import net.liziyu352.sulfurindustry.core.CorrosionRules;
import net.liziyu352.sulfurindustry.core.CustomItem;
import net.liziyu352.sulfurindustry.core.ItemKeys;
import net.liziyu352.sulfurindustry.core.SulfurModule;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;
import org.bukkit.scheduler.BukkitScheduler;

import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * 化学模块：硫磺块/丹砂采集、硫磺池 H2S 收集与毒水、硫酸池、投掷化学瓶、
 * H2S 背包挥发与炼药锅装填/取出。
 *
 * <p>与其他模块的边界：只依赖 core，不 import brewing。两模块共享 CauldronStore，
 * 按 State 划分职责（chem 管 H2S，brewing 管 SULFUROUS/SULFURIC/MERCURY/COPPER_AMALGAM），
 * 同一个 PlayerInteractEvent 上以「手中物品身份 + 锅状态」互斥处理，不会重复消费。</p>
 *
 * <p>hack 声明：</p>
 * <ul>
 *   <li>酸池 AcidPoolStore 只存内存、不持久化：重启后未耗尽酸池消失（见 AcidPoolStore 类注释）。</li>
 *   <li>H2S 瓶挥发靠物品 PDC 记录「首次扫描到的时间」且不续期，而不是滑动窗口；
 *       记录随物品移动，放进箱子即停表，天然实现「离开玩家背包不挥发」。</li>
 *   <li>毒水与酸池腐蚀都是定时任务全量扫（只扫在线玩家附近与已加载区块），
 *       没有按区块事件驱动：实现简单，代价是固定周期扫描开销。</li>
 * </ul>
 */
public final class ChemModule implements SulfurModule {

    /** 酸池腐蚀次数：普通酸桶 10 次，返溅的小酸池 3 次。 */
    private static final int MAX_POOL_CORRODES_LEFT = 10;
    private static final int SPLASH_POOL_CORRODES_LEFT = 3;
    private static final int ACID_POOL_CORRODE_PERIOD_TICKS = 200;

    /** H2S 瓶在背包里首次被扫描到的时间戳（epoch 毫秒，字符串）写入物品 PDC。 */
    private static final String KEY_H2S_LAST_CHECK = "h2s_last_check";

    private SulfurIndustry plugin;
    private final AcidPoolStore acidPools = new AcidPoolStore();
    private final Random random = new Random();
    private NamespacedKey h2sLastCheckKey;
    /** 酸池任务的累计 tick，用于把 10 tick 的伤害节奏（每 20 tick 一次）与 200 tick 腐蚀对齐。 */
    private int poolTaskTicks;

    @Override
    public void register(SulfurIndustry plugin) {
        this.plugin = plugin;
        this.h2sLastCheckKey = new NamespacedKey(plugin, KEY_H2S_LAST_CHECK);
        plugin.getServer().getPluginManager().registerEvents(new ChemListener(), plugin);
        BukkitScheduler scheduler = plugin.getServer().getScheduler();
        scheduler.runTaskTimer(plugin, this::tickToxicWater, 20L, 20L);
        scheduler.runTaskTimer(plugin, this::tickAcidPools, 10L, 10L);
        scheduler.runTaskTimer(plugin, this::tickH2sInventory, 20L, 20L);
        scheduler.runTaskTimer(plugin, this::tickH2sCauldrons, 20L, 20L);
        plugin.getLogger().info("ChemModule registered");
    }

    // ------------------------------------------------------------------ 毒水

    /** 每 20 tick 扫在线玩家：2 格内存在「强硫块上方的水」就施加酸蚀 debuff 并冒少量烟；附近生物同判。 */
    private void tickToxicWater() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Location loc = player.getLocation();
            World world = loc.getWorld();
            if (world == null) continue;
            if (nearToxicWater(loc, 2)) {
                CorrosionRules.applyAcidDebuff(player, 100, false);
                world.spawnParticle(Particle.CLOUD, loc.clone().add(0, 1.0, 0), 4, 0.3, 0.2, 0.3, 0.01);
            }
            // 生物以玩家为观察中心做近邻扫描：没有玩家在附近时生物不结算，省去全服实体扫描的开销
            for (LivingEntity nearby : world.getNearbyLivingEntities(loc, 4.0)) {
                if (nearby instanceof Player || nearby.isDead()) continue;
                Location entLoc = nearby.getLocation();
                if (nearToxicWater(entLoc, 2)) {
                    CorrosionRules.applyAcidDebuff(nearby, 100, false);
                    world.spawnParticle(Particle.CLOUD, entLoc.clone().add(0, 1.0, 0), 3, 0.3, 0.2, 0.3, 0.01);
                }
            }
        }
    }

    /** 以 location 为中心、半径 radius 的立方体内是否有「类型 WATER 且正下方 typeAt==STRONG_SULFUR_BLOCK」。 */
    private boolean nearToxicWater(Location center, int radius) {
        World world = center.getWorld();
        if (world == null) return false;
        int bx = center.getBlockX();
        int by = center.getBlockY();
        int bz = center.getBlockZ();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                int y = by + dy;
                if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;
                for (int dz = -radius; dz <= radius; dz++) {
                    int x = bx + dx;
                    int z = bz + dz;
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                    Block block = world.getBlockAt(x, y, z);
                    if (block.getType() != Material.WATER) continue;
                    if (plugin.blocks().typeAt(block.getRelative(BlockFace.DOWN)) == CustomItem.STRONG_SULFUR_BLOCK) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ 酸池

    /** 每 10 tick：酸池冒 COMPOSTER 粒子、蚀伤 1.5 格内生物（满酸防护免疫）、按存活时长清掉落物；每 200 tick 腐蚀一个方块。 */
    private void tickAcidPools() {
        poolTaskTicks += 10;
        boolean damageTick = poolTaskTicks % 20 == 0;
        boolean corrodeTick = poolTaskTicks % ACID_POOL_CORRODE_PERIOD_TICKS == 0;
        double armorDps = plugin.config().getDouble("corrosion.armor-dps", 2.0);
        int dropLifetimeTicks = plugin.config().getInt("corrosion.drop-lifetime-seconds", 30) * 20;
        for (AcidPoolStore.Pool pool : acidPools.all()) {
            Location blockLoc = pool.location();
            World world = blockLoc.getWorld();
            if (world == null) continue;
            if (!world.isChunkLoaded(blockLoc.getBlockX() >> 4, blockLoc.getBlockZ() >> 4)) continue;
            Location center = blockLoc.clone().add(0.5, 0.5, 0.5);
            world.spawnParticle(Particle.COMPOSTER, center, 2, 0.25, 0.15, 0.25, 0.0);
            for (LivingEntity entity : world.getNearbyLivingEntities(center, 1.5)) {
                if (entity.isDead()) continue;
                if (CorrosionRules.hasFullAcidProtection(entity)) continue;
                CorrosionRules.applyAcidDebuff(entity, 100, true);
                CorrosionRules.damageArmor(entity, armorDps);
                // 每秒 1.0 点直接伤害：任务每 10 tick 跑一次，只在偶数次（20 tick）造成伤害
                if (damageTick) entity.damage(1.0);
            }
            for (Item item : world.getNearbyEntitiesByType(Item.class, center, 1.5)) {
                if (item.getTicksLived() > dropLifetimeTicks) item.remove();
            }
            if (corrodeTick) corrodeNearestBlock(pool, world, blockLoc);
        }
    }

    /** 在酸池 3x3x3 内找第一个可腐蚀方块并处理；找到一次就让 corrodesLeft-1，耗尽移除酸池。 */
    private void corrodeNearestBlock(AcidPoolStore.Pool pool, World world, Location poolBlockLoc) {
        Block origin = world.getBlockAt(poolBlockLoc);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Block candidate = origin.getRelative(dx, dy, dz);
                    if (!world.isChunkLoaded(candidate.getX() >> 4, candidate.getZ() >> 4)) continue;
                    Material current = candidate.getType();
                    if (current.isAir()) continue;
                    Material result = CorrosionRules.corrodeResult(current);
                    if (result == null) continue;
                    BlockState state = candidate.getState();
                    if (state instanceof TileState tile
                            && tile.getPersistentDataContainer().has(ItemKeys.BLOCK_COATED, PersistentDataType.BYTE)) {
                        continue;
                    }
                    candidate.setType(result);
                    if (result.name().contains("COPPER") && current != result) {
                        // 设计：酸蚀除锈会析出青金石（1~2 个），作为副产物奖励
                        int amount = 1 + random.nextInt(2);
                        world.dropItemNaturally(candidate.getLocation().add(0.5, 0.5, 0.5),
                                new ItemStack(Material.LAPIS_LAZULI, amount));
                    }
                    pool.decrement();
                    if (pool.corrodesLeft() <= 0) acidPools.remove(pool);
                    return;
                }
            }
        }
    }

    // ------------------------------------------------------------------ H2S 背包挥发

    /**
     * 每 20 tick 扫在线玩家主背包槽 0..35 与副手：H2S 瓶只在被玩家「带着」时才会被写入首次时间，
     * 放进箱子/潜影盒/打开容器里的瓶子不在任何玩家背包中，天然停表不挥发。
     * 不扫盔甲栏（盔甲不可能是 H2S 瓶）。
     */
    private void tickH2sInventory() {
        long now = System.currentTimeMillis();
        long evaporateMillis = plugin.config().getInt("brewing.h2s-inventory-evaporate-seconds", 60) * 1000L;
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerInventory inventory = player.getInventory();
            for (int slot = 0; slot < 36; slot++) {
                ItemStack updated = processH2sStack(inventory.getItem(slot), now, evaporateMillis);
                if (updated != null) inventory.setItem(slot, updated);
            }
            ItemStack updatedOffHand = processH2sStack(inventory.getItemInOffHand(), now, evaporateMillis);
            if (updatedOffHand != null) inventory.setItemInOffHand(updatedOffHand);
        }
    }

    /** 返回需要写回槽位的物品（初次写入时间或挥发成水瓶），无需改动返回 null。 */
    private ItemStack processH2sStack(ItemStack stack, long now, long evaporateMillis) {
        if (plugin.items().getCustomItem(stack) != CustomItem.H2S_BOTTLE) return null;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return null;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        String raw = pdc.get(h2sLastCheckKey, PersistentDataType.STRING);
        if (raw != null) {
            try {
                long firstSeen = Long.parseLong(raw);
                // 未超时直接返回 null，不重复写 PDC：每次扫描都改 meta 会触发无谓的槽位同步
                if (now - firstSeen <= evaporateMillis) return null;
                ItemStack water = new ItemStack(Material.POTION, Math.max(1, stack.getAmount()));
                if (water.getItemMeta() instanceof PotionMeta potionMeta) {
                    potionMeta.setBasePotionType(PotionType.WATER);
                    water.setItemMeta(potionMeta);
                }
                return water;
            } catch (NumberFormatException e) {
                // 时间戳损坏（旧数据/手改）：落到下面重写为当前时间，当作刚发现重新计时
            }
        }
        pdc.set(h2sLastCheckKey, PersistentDataType.STRING, Long.toString(now));
        stack.setItemMeta(meta);
        return stack;
    }

    // ------------------------------------------------------------------ H2S 锅

    /** 每 20 tick：H2S 锅的 timestamp 超过蒸发时限后移除状态，并让锅变回装 1 级水并冒烟。 */
    private void tickH2sCauldrons() {
        long now = System.currentTimeMillis();
        long limitMillis = plugin.config().getInt("brewing.h2s-cauldron-evaporate-seconds", 300) * 1000L;
        for (Map.Entry<String, CauldronStore.Entry> entry : plugin.cauldrons().snapshot().entrySet()) {
            CauldronStore.Entry value = entry.getValue();
            if (value.state() != CauldronStore.State.H2S) continue;
            if (now - value.timestamp() <= limitMillis) continue;
            String key = entry.getKey();
            plugin.cauldrons().remove(key);
            Location loc = parseKey(key);
            if (loc == null) continue;
            World world = loc.getWorld();
            if (world == null || !world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) continue;
            Block block = world.getBlockAt(loc);
            Material type = block.getType();
            if (type == Material.WATER_CAULDRON || type == Material.CAULDRON) {
                setWaterCauldron(block, 1);
                world.spawnParticle(Particle.CLOUD, block.getLocation().add(0.5, 0.8, 0.5), 8, 0.25, 0.2, 0.25, 0.01);
            }
        }
    }

    /** 把 CauldronStore 的 worldUUID;x;y;z key 解析回 Location；格式异常或世界未加载返回 null。 */
    private static Location parseKey(String key) {
        String[] parts = key.split(";");
        if (parts.length != 4) return null;
        try {
            World world = Bukkit.getWorld(UUID.fromString(parts[0]));
            if (world == null) return null;
            return new Location(world, Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 1.20.4 没有 WaterCauldron 专用 BlockData 类，WATER_CAULDRON 的 water level 就是 Levelled（1..3）。 */
    private static void setWaterCauldron(Block block, int level) {
        block.setType(Material.WATER_CAULDRON);
        BlockData data = block.getBlockData();
        if (data instanceof Levelled levelled) {
            levelled.setLevel(level);
            block.setBlockData(levelled);
        }
    }

    // ------------------------------------------------------------------ 事件

    private final class ChemListener implements Listener {

        @EventHandler(ignoreCancelled = true)
        public void onBlockBreak(BlockBreakEvent event) {
            Block block = event.getBlock();
            CustomItem type = plugin.blocks().typeAt(block);
            if (type == null) {
                clearH2sCauldronStateIfBroken(block);
                return;
            }
            switch (type) {
                case SULFUR_BLOCK -> {
                    event.setDropItems(false);
                    dropPowder(block, 2 + random.nextInt(3));
                    plugin.blocks().unmark(block);
                }
                case STRONG_SULFUR_BLOCK -> {
                    // 简化决策：设计文稿未定义强硫块挖掘产物，按普通硫磺块产量减半（1~2 粉）处理
                    event.setDropItems(false);
                    dropPowder(block, 1 + random.nextInt(2));
                    plugin.blocks().unmark(block);
                }
                case CINNABAR_ORE -> {
                    // 设计：丹砂只能靠铁桶右键整块收集，直接挖不给掉落，避免绕开桶收集机制
                    event.setDropItems(false);
                    plugin.blocks().unmark(block);
                }
                default -> { }
            }
        }

        @EventHandler
        public void onPlayerInteract(PlayerInteractEvent event) {
            if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
            if (event.getHand() != EquipmentSlot.HAND) return;
            Block block = event.getClickedBlock();
            if (block == null) return;
            Player player = event.getPlayer();
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand == null) return;
            CustomItem handCustom = plugin.items().getCustomItem(hand);
            Material handType = hand.getType();

            // 丹砂只能用铁桶收集：直接挖碎掉，右键整块装桶
            if (plugin.blocks().typeAt(block) == CustomItem.CINNABAR_ORE) {
                if (handCustom == null && handType == Material.BUCKET) {
                    event.setCancelled(true);
                    consumeOneInMainHand(player);
                    giveOrDrop(player, plugin.items().create(CustomItem.CINNABAR_BUCKET));
                    plugin.blocks().unmark(block);
                    block.setType(Material.AIR);
                }
                return;
            }

            // 硫磺池：强硫块上方的水。玻璃瓶可取 H2S 且水源不消耗；空铁桶直接报废
            if (isSulfurPoolWater(block)) {
                if (handCustom == null && handType == Material.GLASS_BOTTLE) {
                    event.setCancelled(true);
                    replaceOneInMainHand(player, plugin.items().create(CustomItem.H2S_BOTTLE));
                    return;
                }
                if (handCustom == null && handType == Material.BUCKET) {
                    event.setCancelled(true);
                    consumeOneInMainHand(player);
                    player.sendMessage(Component.text("铁桶被硫化氢腐蚀了！"));
                    return;
                }
            }

            // 浓硫酸桶：倒在点击方块的上方格。上方不是空气时不放置也不消耗桶，避免酸池埋进方块里
            if (handCustom == CustomItem.SULFURIC_ACID_BUCKET) {
                event.setCancelled(true);
                Block above = block.getRelative(BlockFace.UP);
                if (!above.getType().isAir()) return;
                acidPools.put(above.getLocation(), MAX_POOL_CORRODES_LEFT);
                replaceOneInMainHand(player, new ItemStack(Material.BUCKET));
                return;
            }

            // H2S 瓶装锅：只能装进空锅（Material.CAULDRON）
            if (handCustom == CustomItem.H2S_BOTTLE) {
                if (block.getType() == Material.CAULDRON) {
                    event.setCancelled(true);
                    String key = CauldronStore.keyOf(block.getLocation());
                    plugin.cauldrons().set(key, new CauldronStore.Entry(CauldronStore.State.H2S, 3, System.currentTimeMillis()));
                    setWaterCauldron(block, 1);
                    consumeOneInMainHand(player);
                }
                return;
            }

            if (block.getType() != Material.WATER_CAULDRON) return;
            String key = CauldronStore.keyOf(block.getLocation());
            CauldronStore.Entry entry = plugin.cauldrons().get(key);

            // H2S 锅：玻璃瓶取回一瓶，progress 递减，取完锅变空
            if (handCustom == null && handType == Material.GLASS_BOTTLE
                    && entry != null && entry.state() == CauldronStore.State.H2S) {
                event.setCancelled(true);
                int left = entry.progress() - 1;
                if (left <= 0) {
                    plugin.cauldrons().remove(key);
                    block.setType(Material.CAULDRON);
                } else {
                    plugin.cauldrons().set(key, new CauldronStore.Entry(CauldronStore.State.H2S, left, entry.timestamp()));
                }
                replaceOneInMainHand(player, plugin.items().create(CustomItem.H2S_BOTTLE));
                return;
            }

            // 防止原版用空桶舀走 H2S 锅的占位水导致方块变空锅而状态残留
            if (handCustom == null && handType == Material.BUCKET
                    && entry != null && entry.state() == CauldronStore.State.H2S) {
                event.setCancelled(true);
            }
        }

        @EventHandler
        public void onPotionSplash(PotionSplashEvent event) {
            CustomItem chemical = plugin.items().getCustomItem(event.getEntity().getItem());
            if (chemical == CustomItem.SULFURIC_ACID_BOTTLE) {
                event.setCancelled(true);
                double damage = plugin.config().getDouble("combat.acid-bottle-damage", 5.0);
                double armorDps = plugin.config().getDouble("corrosion.armor-dps", 2.0);
                for (LivingEntity entity : event.getAffectedEntities()) {
                    if (entity.isDead()) continue;
                    // 穿满酸防护装的实体连酸雾/溅射酸都不吃，完全免疫
                    if (CorrosionRules.hasFullAcidProtection(entity)) continue;
                    entity.damage(damage);
                    CorrosionRules.applyAcidDebuff(entity, 200, true);
                    CorrosionRules.damageArmor(entity, armorDps);
                }
                Location hit = event.getEntity().getLocation();
                World world = hit.getWorld();
                if (world != null) {
                    acidPools.put(new Location(world, hit.getBlockX(), hit.getBlockY(), hit.getBlockZ()),
                            SPLASH_POOL_CORRODES_LEFT);
                }
                event.getEntity().remove();
            } else if (chemical == CustomItem.H2S_BOTTLE) {
                event.setCancelled(true);
                double damage = plugin.config().getDouble("combat.h2s-bottle-damage", 6.0);
                for (LivingEntity entity : event.getAffectedEntities()) {
                    if (entity.isDead()) continue;
                    entity.damage(damage);
                    CorrosionRules.applyH2sDebuff(entity, 200);
                }
                Location hit = event.getEntity().getLocation();
                plugin.pollution().add(hit.getChunk(), 1, "h2s-throw");
                event.getEntity().remove();
            }
        }

        private void dropPowder(Block block, int amount) {
            if (amount <= 0) return;
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5),
                    plugin.items().create(CustomItem.SULFUR_POWDER, amount));
        }

        /** 方块被挖掉（类型仍为旧方块时触发）就清掉该位置的 H2S 锅状态，避免蒸发任务在空位放水锅。 */
        private void clearH2sCauldronStateIfBroken(Block block) {
            Material type = block.getType();
            if (type != Material.CAULDRON && type != Material.WATER_CAULDRON) return;
            String key = CauldronStore.keyOf(block.getLocation());
            CauldronStore.Entry entry = plugin.cauldrons().get(key);
            if (entry != null && entry.state() == CauldronStore.State.H2S) {
                plugin.cauldrons().remove(key);
            }
        }

        private boolean isSulfurPoolWater(Block block) {
            if (block.getType() != Material.WATER) return false;
            return plugin.blocks().typeAt(block.getRelative(BlockFace.DOWN)) == CustomItem.STRONG_SULFUR_BLOCK;
        }
    }

    // ------------------------------------------------------------------ 背包操作小工具

    /** 主手物品数量 -1，减到 0 清空槽位。调用方已确认主手有物品。 */
    private static void consumeOneInMainHand(Player player) {
        PlayerInventory inventory = player.getInventory();
        ItemStack hand = inventory.getItemInMainHand();
        if (hand == null || hand.getType().isAir()) return;
        if (hand.getAmount() <= 1) {
            inventory.setItemInMainHand(null);
        } else {
            hand.setAmount(hand.getAmount() - 1);
        }
    }

    /** 主手物品消耗 1 个并换入 replacement；叠了多个时只扣 1 个，换出的物品进背包/掉落。 */
    private static void replaceOneInMainHand(Player player, ItemStack replacement) {
        PlayerInventory inventory = player.getInventory();
        ItemStack hand = inventory.getItemInMainHand();
        if (hand == null || hand.getType().isAir()) return;
        if (hand.getAmount() <= 1) {
            inventory.setItemInMainHand(replacement);
        } else {
            hand.setAmount(hand.getAmount() - 1);
            giveOrDrop(player, replacement);
        }
    }

    /** 背包满时多出来的物品掉在玩家脚下（natural 掉落），不吞物品。 */
    private static void giveOrDrop(Player player, ItemStack stack) {
        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) return;
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack);
        for (ItemStack rest : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), rest);
        }
    }
}
