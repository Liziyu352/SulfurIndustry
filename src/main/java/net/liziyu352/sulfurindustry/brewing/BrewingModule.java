package net.liziyu352.sulfurindustry.brewing;

import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.CauldronStore;
import net.liziyu352.sulfurindustry.core.CustomItem;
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
import org.bukkit.block.BrewingStand;
import org.bukkit.block.Hopper;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.scheduler.BukkitScheduler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * 酿造与冶炼模块：酿造台用硫磺粉把水瓶酿成亚硫酸、炼药锅氧化成浓硫酸、
 * 汞锅汞齐化（金锭→金汞齐，铜锭→铜汞齐）、丹砂烧汞。
 *
 * <p>hack（watched 集合）：Bukkit 没有「酿造台开始酿造」事件，只能把玩家打开过的
 * 酿造台位置记进内存 Set，再由定时任务每 40 tick 轮询。代价：只轮询被玩家打开过的台
 * （放置后没人开过的台不处理），Set 只增不减（重启清空，内存随打开过的台数缓慢增长）。</p>
 *
 * <p>hack（进度模型）：炼药锅的 progress 按「已氧化的瓶数」计（0..3），允许部分氧化；
 * 锅内液体只是用 WATER_CAULDRON 的 1 级水做视觉占位，状态一律存在 CauldronStore。</p>
 *
 * <p>与 chem 模块边界：本模块不 import chem，只按 CauldronStore.State（除 H2S 外）与
 * 手中自定义物品（SULFUROUS_ACID_BOTTLE / SULFURIC_ACID_BOTTLE / MERCURY_BOTTLE）处理交互，
 * H2S 锅与 H2S 瓶全部归 chem。</p>
 */
public final class BrewingModule implements SulfurModule {

    private static final int BREW_TASK_PERIOD_TICKS = 40;
    private static final int BREW_DURATION_TICKS = 160;
    private static final int OXIDIZE_TASK_PERIOD_TICKS = 200;
    private static final int ALLOY_TASK_PERIOD_TICKS = 40;
    private static final int MAX_PROGRESS = 3;

    private SulfurIndustry plugin;
    /** 玩家打开过的酿造台位置；只增不减（hack，见类注释）。 */
    private final Set<String> watchedBrewingStands = new HashSet<>();
    /** 进行中的亚硫酸批：位置 key → 剩余 tick 数。 */
    private final Map<String, Integer> brewingTimers = new HashMap<>();
    private final Random random = new Random();

    @Override
    public void register(SulfurIndustry plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(new BrewingListener(), plugin);
        BukkitScheduler scheduler = plugin.getServer().getScheduler();
        scheduler.runTaskTimer(plugin, this::tickBrewingStands, BREW_TASK_PERIOD_TICKS, BREW_TASK_PERIOD_TICKS);
        scheduler.runTaskTimer(plugin, this::tickOxidizeCauldrons, OXIDIZE_TASK_PERIOD_TICKS, OXIDIZE_TASK_PERIOD_TICKS);
        scheduler.runTaskTimer(plugin, this::tickMercuryCauldrons, ALLOY_TASK_PERIOD_TICKS, ALLOY_TASK_PERIOD_TICKS);
        plugin.getServer().addRecipe(new FurnaceRecipe(
                new NamespacedKey(plugin, "smelt-cinnabar"),
                plugin.items().create(CustomItem.MERCURY_BOTTLE),
                new RecipeChoice.ExactChoice(plugin.items().create(CustomItem.CINNABAR_BUCKET)),
                0.35f,
                100));
        plugin.getLogger().info("BrewingModule registered");
    }

    // ------------------------------------------------------------------ 酿造台：亚硫酸

    /**
     * 每 40 tick 遍历打开登记过的酿造台：
     * - 未开批且「顶部是硫磺粉 + 0..2 槽有水瓶」→ 开一个 160 tick（8s）的计时；
     * - 计时中的台：只有方块仍是酿造台且区块已加载才扣 40 tick，扣到 0 结算整批。
     * 区块卸载时计时冻结（保留剩余 tick），避免在未加载区块上操作方块。
     */
    private void tickBrewingStands() {
        for (String key : new ArrayList<>(watchedBrewingStands)) {
            Location loc = parseKey(key);
            if (loc == null) continue;
            World world = loc.getWorld();
            if (world == null || !world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) continue;
            Block block = world.getBlockAt(loc);
            if (block.getType() != Material.BREWING_STAND || !(block.getState() instanceof BrewingStand stand)) {
                // 台子被拆/换掉：丢弃计时器；watched 里的旧位置按 hack 约定保留
                brewingTimers.remove(key);
                continue;
            }
            Integer ticksLeft = brewingTimers.get(key);
            if (ticksLeft != null) {
                ticksLeft -= BREW_TASK_PERIOD_TICKS;
                if (ticksLeft <= 0) {
                    brewingTimers.remove(key);
                    finishBrew(block, stand);
                } else {
                    brewingTimers.put(key, ticksLeft);
                }
            } else if (canStartBrew(stand)) {
                brewingTimers.put(key, BREW_DURATION_TICKS);
            }
        }
    }

    /** 开批条件：顶部原料是自定义硫磺粉，且 0..2 槽至少有一瓶「水瓶」。 */
    private boolean canStartBrew(BrewingStand stand) {
        BrewerInventory inventory = stand.getInventory();
        if (plugin.items().getCustomItem(inventory.getIngredient()) != CustomItem.SULFUR_POWDER) return false;
        for (int slot = 0; slot < 3; slot++) {
            if (isWaterBottle(inventory.getItem(slot))) return true;
        }
        return false;
    }

    /** 水瓶判定：Material.POTION 且 PDC 无 CUSTOM_ITEM（自定义药水同材质，必须靠 PDC 区分）。 */
    private boolean isWaterBottle(ItemStack stack) {
        if (stack == null || stack.getType() != Material.POTION) return false;
        return plugin.items().getCustomItem(stack) == null;
    }

    /** 结算整批：全部水瓶槽 → SULFUROUS_ACID_BOTTLE，硫磺粉 -1；漏斗环保逐瓶抵 1 点污染。 */
    private void finishBrew(Block block, BrewingStand stand) {
        BrewerInventory inventory = stand.getInventory();
        ItemStack ingredient = inventory.getIngredient();
        if (plugin.items().getCustomItem(ingredient) != CustomItem.SULFUR_POWDER) return;
        List<Integer> bottleSlots = new ArrayList<>(3);
        for (int slot = 0; slot < 3; slot++) {
            if (isWaterBottle(inventory.getItem(slot))) bottleSlots.add(slot);
        }
        if (bottleSlots.isEmpty()) return;
        for (int slot : bottleSlots) {
            inventory.setItem(slot, plugin.items().create(CustomItem.SULFUROUS_ACID_BOTTLE));
            if (!scrubWithHopper(block)) {
                plugin.pollution().add(block.getChunk(), 1, "brew-sulfurous");
            }
        }
        if (ingredient.getAmount() <= 1) {
            inventory.setIngredient(null);
        } else {
            ingredient.setAmount(ingredient.getAmount() - 1);
            inventory.setIngredient(ingredient);
        }
        stand.update();
    }

    // ------------------------------------------------------------------ 炼药锅：氧化

    /**
     * 每 200 tick 遍历 SULFUROUS 锅（区块加载）：10% 概率 progress+1；
     * progress>=3 → state 变 SULFURIC（progress 保持 3）。漏斗环保失败则记 1 点污染。
     * 简化决策：progress 表示「已氧化的瓶数」，允许部分氧化（1/2 进度时仍可用玻璃瓶取出或继续氧化）。
     */
    private void tickOxidizeCauldrons() {
        for (Map.Entry<String, CauldronStore.Entry> mapEntry : plugin.cauldrons().snapshot().entrySet()) {
            CauldronStore.Entry entry = mapEntry.getValue();
            if (entry.state() != CauldronStore.State.SULFUROUS) continue;
            String key = mapEntry.getKey();
            Location loc = parseKey(key);
            if (loc == null) continue;
            World world = loc.getWorld();
            if (world == null || !world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) continue;
            Block block = world.getBlockAt(loc);
            if (block.getType() != Material.WATER_CAULDRON) {
                // 方块已不是装水锅（被挖/被替换）：丢弃失效状态，避免状态挂在别的方块上
                plugin.cauldrons().remove(key);
                continue;
            }
            if (random.nextInt(10) != 0) continue;
            int nextProgress = Math.min(entry.progress() + 1, MAX_PROGRESS);
            CauldronStore.State nextState = nextProgress >= MAX_PROGRESS
                    ? CauldronStore.State.SULFURIC : CauldronStore.State.SULFUROUS;
            plugin.cauldrons().set(key, new CauldronStore.Entry(nextState, nextProgress, entry.timestamp()));
            if (!scrubWithHopper(block)) {
                plugin.pollution().add(block.getChunk(), 1, "oxidize");
            }
        }
    }

    // ------------------------------------------------------------------ 汞锅：合金

    /**
     * 每 40 tick 遍历 MERCURY 锅（区块加载）：锅上方 1.5 格内的掉落物
     * - 金锭 → 吃掉金锭，掉 3 个 GOLD_AMALGAM_BOTTLE，清状态并把锅变空；
     * - 铜锭 → 吃掉铜锭，状态改 COPPER_AMALGAM（简化决策：锅不清空，一锅铜汞齐可反复用于镀层）。
     */
    private void tickMercuryCauldrons() {
        for (Map.Entry<String, CauldronStore.Entry> mapEntry : plugin.cauldrons().snapshot().entrySet()) {
            CauldronStore.Entry entry = mapEntry.getValue();
            if (entry.state() != CauldronStore.State.MERCURY) continue;
            String key = mapEntry.getKey();
            Location loc = parseKey(key);
            if (loc == null) continue;
            World world = loc.getWorld();
            if (world == null || !world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) continue;
            Block block = world.getBlockAt(loc);
            if (block.getType() != Material.WATER_CAULDRON) {
                plugin.cauldrons().remove(key);
                continue;
            }
            Location above = block.getLocation().add(0.5, 1.5, 0.5);
            for (Item dropped : world.getNearbyEntitiesByType(Item.class, above, 1.5)) {
                if (dropped.isDead()) continue;
                Material type = dropped.getItemStack().getType();
                if (type == Material.GOLD_INGOT) {
                    dropped.remove();
                    world.dropItemNaturally(block.getLocation().add(0.5, 1.0, 0.5),
                            plugin.items().create(CustomItem.GOLD_AMALGAM_BOTTLE, 3));
                    plugin.cauldrons().remove(key);
                    block.setType(Material.CAULDRON);
                    break;
                }
                if (type == Material.COPPER_INGOT) {
                    dropped.remove();
                    plugin.cauldrons().set(key, new CauldronStore.Entry(
                            CauldronStore.State.COPPER_AMALGAM, entry.progress(), entry.timestamp()));
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------------ 漏斗环保

    /**
     * 漏斗环保：target 正下方是 HOPPER 且漏斗内至少 1 个 WATER_BUCKET → 扣 1 桶、把
     * SULFUROUS_ACID_BUCKET 放回漏斗（水吸收 SO2 变成亚硫酸），返回 true 表示本次不计污染。
     * 桶满加不进去时多余的亚硫酸桶自然掉在漏斗位置，不吞物品。
     */
    private boolean scrubWithHopper(Block target) {
        Block below = target.getRelative(BlockFace.DOWN);
        if (below.getType() != Material.HOPPER) return false;
        BlockState state = below.getState();
        if (!(state instanceof Hopper hopper)) return false;
        Inventory inventory = hopper.getInventory();
        int waterSlot = -1;
        for (int i = 0; i < inventory.getSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack != null && stack.getType() == Material.WATER_BUCKET) {
                waterSlot = i;
                break;
            }
        }
        if (waterSlot < 0) return false;
        ItemStack water = inventory.getItem(waterSlot);
        if (water.getAmount() <= 1) {
            inventory.setItem(waterSlot, null);
        } else {
            water.setAmount(water.getAmount() - 1);
        }
        Map<Integer, ItemStack> leftover = inventory.addItem(plugin.items().create(CustomItem.SULFUROUS_ACID_BUCKET));
        for (ItemStack rest : leftover.values()) {
            below.getWorld().dropItemNaturally(below.getLocation().add(0.5, 0.5, 0.5), rest);
        }
        hopper.update();
        return true;
    }

    // ------------------------------------------------------------------ 位置 key 与工具

    /** 复用 CauldronStore 的 worldUUID;x;y;z 格式做任意方块位置 key，便于 parseKey 通用。 */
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

    private static void giveOrDrop(Player player, ItemStack stack) {
        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) return;
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack);
        for (ItemStack rest : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), rest);
        }
    }

    // ------------------------------------------------------------------ 事件

    private final class BrewingListener implements Listener {

        @EventHandler
        public void onPlayerInteract(PlayerInteractEvent event) {
            if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
            if (event.getHand() != EquipmentSlot.HAND) return;
            Block block = event.getClickedBlock();
            if (block == null) return;

            // 打开酿造台时登记位置（hack：没有酿造开始事件，只能轮询打开过的台）
            if (block.getType() == Material.BREWING_STAND) {
                watchedBrewingStands.add(CauldronStore.keyOf(block.getLocation()));
                return;
            }

            Material blockType = block.getType();
            if (blockType != Material.CAULDRON && blockType != Material.WATER_CAULDRON) return;
            Player player = event.getPlayer();
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand == null || hand.getType().isAir()) return;
            CustomItem handCustom = plugin.items().getCustomItem(hand);
            Material handType = hand.getType();
            String key = CauldronStore.keyOf(block.getLocation());
            CauldronStore.Entry entry = plugin.cauldrons().get(key);

            // 亚硫酸入锅：空锅（progress=1）或已有 SULFUROUS 锅（progress+1，封顶 3）
            if (handCustom == CustomItem.SULFUROUS_ACID_BOTTLE) {
                boolean emptyCauldron = blockType == Material.CAULDRON;
                boolean sulfurousCauldron = blockType == Material.WATER_CAULDRON && entry != null
                        && entry.state() == CauldronStore.State.SULFUROUS;
                if (emptyCauldron || sulfurousCauldron) {
                    event.setCancelled(true);
                    int progress = sulfurousCauldron ? Math.min(entry.progress() + 1, MAX_PROGRESS) : 1;
                    plugin.cauldrons().set(key, new CauldronStore.Entry(CauldronStore.State.SULFUROUS, progress, 0L));
                    setWaterCauldron(block, 1);
                    consumeOneInMainHand(player);
                }
                return;
            }

            // 汞入锅：只能倒进空锅
            if (handCustom == CustomItem.MERCURY_BOTTLE) {
                if (blockType == Material.CAULDRON) {
                    event.setCancelled(true);
                    plugin.cauldrons().set(key, new CauldronStore.Entry(CauldronStore.State.MERCURY, 0, System.currentTimeMillis()));
                    setWaterCauldron(block, 1);
                    consumeOneInMainHand(player);
                }
                return;
            }

            // 浓硫酸取出：玻璃瓶从 SULFURIC 锅取 1 瓶，progress-1，到 0 时锅清空
            if (handCustom == null && handType == Material.GLASS_BOTTLE
                    && blockType == Material.WATER_CAULDRON
                    && entry != null && entry.state() == CauldronStore.State.SULFURIC) {
                event.setCancelled(true);
                int left = entry.progress() - 1;
                if (left <= 0) {
                    plugin.cauldrons().remove(key);
                    block.setType(Material.CAULDRON);
                } else {
                    plugin.cauldrons().set(key, new CauldronStore.Entry(CauldronStore.State.SULFURIC, left, entry.timestamp()));
                }
                replaceOneInMainHand(player, plugin.items().create(CustomItem.SULFURIC_ACID_BOTTLE));
                return;
            }

            // 这些锅里的水只是「锅满」的视觉占位，原版舀水/取水会让锅变空而 CauldronStore 状态残留；
            // H2S 锅由 chem 模块负责取消
            boolean plainBucket = handCustom == null && handType == Material.BUCKET;
            if ((plainBucket || handType == Material.GLASS_BOTTLE) && blockType == Material.WATER_CAULDRON
                    && entry != null && entry.state() != CauldronStore.State.H2S) {
                event.setCancelled(true);
            }
        }

        @EventHandler(ignoreCancelled = true)
        public void onBlockBreak(BlockBreakEvent event) {
            Block block = event.getBlock();
            Material type = block.getType();
            if (type == Material.BREWING_STAND) {
                brewingTimers.remove(CauldronStore.keyOf(block.getLocation()));
                return;
            }
            if (type != Material.CAULDRON && type != Material.WATER_CAULDRON) return;
            String key = CauldronStore.keyOf(block.getLocation());
            CauldronStore.Entry entry = plugin.cauldrons().get(key);
            // 只清本模块负责的锅状态；H2S 由 chem 模块清，避免两边互相越界
            if (entry != null && entry.state() != CauldronStore.State.H2S) {
                plugin.cauldrons().remove(key);
            }
        }

        @EventHandler(ignoreCancelled = true)
        public void onFurnaceSmelt(FurnaceSmeltEvent event) {
            if (plugin.items().getCustomItem(event.getSource()) != CustomItem.CINNABAR_BUCKET) return;
            Block furnace = event.getBlock();
            World world = furnace.getWorld();
            // 烧丹砂时熔炉上方冒 3 个烟粒子，提示有汞蒸气逸出
            world.spawnParticle(Particle.SMOKE_NORMAL, furnace.getLocation().add(0.5, 1.1, 0.5), 3, 0.15, 0.15, 0.15, 0.0);
            if (!scrubWithHopper(furnace)) {
                plugin.pollution().add(furnace.getChunk(), 1, "smelt-mercury");
            }
        }
    }
}
