package net.liziyu352.sulfurindustry.gild;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.CauldronStore;
import net.liziyu352.sulfurindustry.core.CorrosionRules;
import net.liziyu352.sulfurindustry.core.CustomItem;
import net.liziyu352.sulfurindustry.core.ItemKeys;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.GrindstoneInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * 镀金线的事件入口：金汞齐铁砧镀金、汞洗镀、封锁镀金件的修复/附魔/磨石，
 * 以及铜汞齐在炼药锅旁掉落方块时给方块镀铜涂层。
 *
 * <p>hack（PrepareAnvilEvent 拦截）：原版没有铁砧合成配方注册 API，
 * 只能监听 PrepareAnvilEvent 改写结果槽；代价是结果槽内容依赖每次输入变化重算，
 * 且「不可修复/附魔」是通过把结果置空与取消附魔事件模拟出来的，而非物品属性；
 * 引出结果仍由 Paper 的取件处理器按事件结果结算并消耗右侧材料。</p>
 */
final class GildingListener implements Listener {

    /** 镀金在铁砧上的等级花费，避免白嫖高价值附魔/修复。 */
    private static final int GILD_COST = 3;
    /** 铜汞齐锅的有效范围（欧氏距离，格）。 */
    private static final double COATING_RANGE = 2.0;

    private final SulfurIndustry plugin;

    GildingListener(SulfurIndustry plugin) {
        this.plugin = plugin;
    }

    // ---------------------------------------------------------------- 铁砧：镀金 / 洗镀 / 封锁

    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        AnvilInventory inv = event.getInventory();
        ItemStack left = inv.getFirstItem();
        ItemStack right = inv.getSecondItem();
        if (left == null || left.getType().isAir()) {
            return;
        }
        CustomItem rightCustom = plugin.items().getCustomItem(right);

        if (GildingItems.isGilded(left)) {
            if (rightCustom == CustomItem.MERCURY_BOTTLE) {
                // 洗镀：移除标记与 lore，恢复原版可修可附魔
                applyResult(event, inv, GildingItems.stripped(left), false);
                return;
            }
            // 镀金件不允许与原版铁砧做修复/合并/附魔/改名；重复镀金也拒绝，避免 lore 叠加
            // 同时也拒绝已镀金物品再吃金汞齐（结果无意义，且防止绕过成本）
            event.setResult(null);
            inv.setResult(null);
            return;
        }

        if (rightCustom == CustomItem.GOLD_AMALGAM_BOTTLE) {
            // 任何非空物品都可镀金（简化决策：不维护可镀物品白名单，装饰性物品也可镀）
            applyResult(event, inv, GildingItems.gilded(left), true);
            return;
        }
        // 其它 right 维持原版行为（正常修复、合并、附魔、命名）
    }

    /**
     * 统一写入结果槽并按需设置等级花费。
     * 同时调用 event.setResult 与 inv.setResult：前者是 Paper 事件语义，
     * 后者确保直接读结果槽的代码也能看到结果（双保险，顺序无关）。
     */
    private void applyResult(PrepareAnvilEvent event, AnvilInventory inv, ItemStack result, boolean gilding) {
        if (gilding) {
            // hack：AnvilInventory#setRepairCost 在 Paper 1.20.4 是较新 API，用 try-catch 兜底；
            // 代价是若接口在未来/不同实现中缺失，花费回落到默认值（可能不为 3），
            // 但镀金本身不受影响（只在日志留下一条 warning）。
            try {
                inv.setRepairCost(GILD_COST);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Anvil setRepairCost failed: " + e.getMessage());
            }
        }
        event.setResult(result);
        inv.setResult(result);
    }

    // ---------------------------------------------------------------- 附魔台

    // 实际包名是 org.bukkit.event.enchantment（不是 inventory），按 paper-api 1.20.4 为准
    @EventHandler
    public void onPrepareEnchant(PrepareItemEnchantEvent event) {
        if (GildingItems.isGilded(event.getItem())) {
            // 镀金锁定附魔：直接取消准备事件，附魔台不对该物品提供选项
            event.setCancelled(true);
        }
    }

    // ---------------------------------------------------------------- 磨石

    @EventHandler
    public void onPrepareGrindstone(PrepareGrindstoneEvent event) {
        GrindstoneInventory inv = event.getInventory();
        if (GildingItems.isGilded(inv.getUpperItem()) || GildingItems.isGilded(inv.getLowerItem())) {
            // 磨石会剥离附魔并修复，和镀金「不可修复附魔」冲突，直接清空结果
            event.setResult(null);
            inv.setResult(null);
        }
    }

    // ---------------------------------------------------------------- 铜汞齐：掉落镀铜

    /**
     * hack（drop-replace 流程）：实体已生成，无法原地改其物品堆再让它「自然」落地，
     * 因此取消事件、移除旧实体、在原位置掉落新物品。
     * 代价：丢失原掉落物的速度/拾取延迟/归属，叠加数量整组共享一层涂层。
     */
    @EventHandler(ignoreCancelled = true)
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        Item drop = event.getItemDrop();
        ItemStack stack = drop.getItemStack();
        Material material = stack.getType();
        if (!material.isBlock() || CorrosionRules.corrodeResult(material) == null) {
            return;
        }
        if (GildingItems.isCoated(stack)) {
            // 已有涂层，避免反复掉落叠加 lore
            return;
        }
        Location dropLocation = drop.getLocation();
        if (findCopperAmalgamCauldron(dropLocation) == null) {
            return;
        }
        World world = drop.getWorld();
        event.setCancelled(true);
        drop.remove();
        world.dropItem(dropLocation, GildingItems.coatedItem(stack));
        event.getPlayer().sendMessage(Component.text("铜汞齐涂层：方块已镀铜，可抗酸腐蚀", NamedTextColor.BLUE));
    }

    /** 在掉落点欧氏距离 2 格内寻找状态为 COPPER_AMALGAM 的炼药锅。 */
    private Block findCopperAmalgamCauldron(Location location) {
        World world = location.getWorld();
        if (world == null) {
            return null;
        }
        Block center = location.getBlock();
        double maxSq = COATING_RANGE * COATING_RANGE;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    Block block = center.getRelative(dx, dy, dz);
                    Material type = block.getType();
                    if (type != Material.CAULDRON && type != Material.WATER_CAULDRON) {
                        continue;
                    }
                    Location cauldronCenter = block.getLocation().add(0.5, 0.5, 0.5);
                    if (location.distanceSquared(cauldronCenter) > maxSq) {
                        continue;
                    }
                    String key = CauldronStore.keyOf(block.getLocation());
                    CauldronStore.Entry entry = plugin.cauldrons().get(key);
                    if (entry != null && entry.state() == CauldronStore.State.COPPER_AMALGAM) {
                        return block;
                    }
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- 放置：把涂层写进方块 TileState

    @EventHandler(ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!GildingItems.isCoated(event.getItemInHand())) {
            return;
        }
        BlockState state = event.getBlockPlaced().getState();
        // 简化决策：只有 TileState 方块能持久存 PDC；普通方块（草木、铁块等）无法带涂层，
        // 按约定它们放置后失去保护——若在 TileState 上则写入 BLOCK_COATED=1 供腐蚀模块跳过。
        // 注意涂层统一用 BYTE 存（存在即真），而非 ItemKeys 注释里早期的字符串 "coated"。
        if (state instanceof TileState tileState) {
            tileState.getPersistentDataContainer().set(ItemKeys.BLOCK_COATED, PersistentDataType.BYTE, (byte) 1);
            tileState.update();
            event.getPlayer().sendMessage(Component.text("镀铜涂层：该方块已获得抗酸腐蚀保护", NamedTextColor.BLUE));
        }
    }
}
