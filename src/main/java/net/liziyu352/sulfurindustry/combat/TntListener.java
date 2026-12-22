package net.liziyu352.sulfurindustry.combat;

import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.CorrosionRules;
import net.liziyu352.sulfurindustry.core.CustomItem;
import net.liziyu352.sulfurindustry.core.ItemKeys;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** 高爆 TNT / 酸雾弹的实体身份、爆炸结算与方块挖放逻辑。 */
public class TntListener implements Listener {

    /** 酸雾弹已在点燃事件起雾的标记，防止 EntityExplodeEvent 兜底路径重复起雾 */
    private static final NamespacedKey FOG_STARTED = new NamespacedKey(ItemKeys.NAMESPACE, "acid_fog_started");
    private static final int SO2_DEBUFF_TICKS = 160;
    private static final double SO2_DEBUFF_RADIUS = 4.0;

    private final SulfurIndustry plugin;
    private final CombatModule module;

    public TntListener(SulfurIndustry plugin, CombatModule module) {
        this.plugin = plugin;
        this.module = module;
    }

    /**
     * TNT 实体生成时按所在方块把身份写进实体 PDC。
     *
     * <p>hack：自定义 TNT 方块点燃后原方块马上变成 AIR，unmark 时机分散在挖/点燃/爆炸
     * 多条路径，靠查方块判断身份迟早漏；改为实体生成瞬间一次性把身份写进实体 PDC，
     * 后续点燃/爆炸事件直接读实体，代价是方块登记表必须在实体生成时立刻 unmark。</p>
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onTntSpawn(EntitySpawnEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed tnt)) {
            return;
        }
        Block block = tnt.getLocation().getBlock();
        CustomItem type = plugin.blocks().typeAt(block);
        if (!isCustomTnt(type)) {
            return;
        }
        if (event.isCancelled()) {
            // 实体被别的插件拦掉不会存在，但方块照样会被原版移除，必须清掉登记避免残留
            plugin.blocks().unmark(block);
            return;
        }
        // 方块必须仍是 TNT：登记表可能残留旧条目（活塞推动/指令替换等），不能把普通 TNT 误认成自定义 TNT
        if (block.getType() != Material.TNT) {
            plugin.blocks().unmark(block);
            return;
        }
        tnt.getPersistentDataContainer().set(ItemKeys.CUSTOM_ITEM, PersistentDataType.STRING, type.name());
        plugin.blocks().unmark(block);
    }

    /**
     * 点燃事件：高爆 TNT 威力翻倍；酸雾弹取消原版爆炸并在原地起雾。
     *
     * <p>Paper 1.20.4 的 EntityExplodeEvent 没有 setRadius，且在实体伤害结算之后才触发，
     * 拦不住原版爆炸伤害；而 Explosion.explode() 在 radius < 0.1 时直接返回、不会触发
     * EntityExplodeEvent。因此酸雾弹只能在 ExplosionPrimeEvent 直接取消：PrimedTnt 被取消后
     * 同 tick 仍会被原版移除，地形/伤害/击退全部不生效，酸雾由本模块自行结算。</p>
     */
    @EventHandler
    public void onPrime(ExplosionPrimeEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed tnt)) {
            return;
        }
        String id = tnt.getPersistentDataContainer().get(ItemKeys.CUSTOM_ITEM, PersistentDataType.STRING);
        if (CustomItem.HIGH_EXPLOSIVE_TNT.name().equals(id)) {
            event.setRadius(event.getRadius() * 2f);
        } else if (CustomItem.ACID_FOG_BOMB.name().equals(id)) {
            event.setCancelled(true);
            tnt.getPersistentDataContainer().set(FOG_STARTED, PersistentDataType.BYTE, (byte) 1);
            plugin.pollution().add(tnt.getLocation().getChunk(), 1, "acid-fog");
            module.startFog(tnt.getLocation());
        }
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed tnt)) {
            return;
        }
        String id = tnt.getPersistentDataContainer().get(ItemKeys.CUSTOM_ITEM, PersistentDataType.STRING);
        if (CustomItem.HIGH_EXPLOSIVE_TNT.name().equals(id)) {
            onHighExplosiveExplode(event);
        } else if (CustomItem.ACID_FOG_BOMB.name().equals(id)) {
            onAcidFogExplode(event, tnt);
        }
    }

    private void onHighExplosiveExplode(EntityExplodeEvent event) {
        Location loc = event.getLocation();
        // 设计：硫磺燃烧产生 SO2，按爆炸所在区块计 1 点污染
        plugin.pollution().add(loc.getChunk(), 1, "high-explosion");
        World world = loc.getWorld();
        if (world == null) {
            return;
        }
        double radiusSq = SO2_DEBUFF_RADIUS * SO2_DEBUFF_RADIUS;
        for (Entity entity : world.getNearbyEntities(loc, SO2_DEBUFF_RADIUS, SO2_DEBUFF_RADIUS, SO2_DEBUFF_RADIUS)) {
            if (!(entity instanceof LivingEntity living)) {
                continue;
            }
            if (living.isDead() || !living.isValid()) {
                continue;
            }
            if (living.getLocation().distanceSquared(loc) > radiusSq) {
                continue;
            }
            if (!CorrosionRules.hasFullAcidProtection(living)) {
                CorrosionRules.applyAcidDebuff(living, SO2_DEBUFF_TICKS, false);
            }
        }
        world.spawnParticle(Particle.EXPLOSION_LARGE, loc, 1);
        world.spawnParticle(Particle.SMOKE_LARGE, loc, 40, 1.5, 1.5, 1.5, 0.02);
    }

    private void onAcidFogExplode(EntityExplodeEvent event, TNTPrimed tnt) {
        // 兜底：正常路径已在 ExplosionPrimeEvent 取消原版爆炸，不会走到这里；
        // 若被别的插件改回未取消/手工触发，则清空方块列表并取消事件，保证不破坏地形。
        event.blockList().clear();
        event.setCancelled(true);
        if (tnt.getPersistentDataContainer().has(FOG_STARTED, PersistentDataType.BYTE)) {
            return;
        }
        tnt.getPersistentDataContainer().set(FOG_STARTED, PersistentDataType.BYTE, (byte) 1);
        plugin.pollution().add(event.getLocation().getChunk(), 1, "acid-fog");
        module.startFog(event.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        CustomItem type = plugin.items().getCustomItem(event.getItemInHand());
        if (!isCustomTnt(type)) {
            return;
        }
        // 自定义方块放置后就是原版 TNT 方块，物品 PDC 随放置消失，必须靠 CustomBlockStore 登记位置
        plugin.blocks().mark(event.getBlockPlaced(), type);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        CustomItem type = plugin.blocks().typeAt(block);
        if (!isCustomTnt(type)) {
            return;
        }
        plugin.blocks().unmark(block);
        // 登记表可能残留旧条目；方块已不是 TNT 时只清登记，不能掉出自定义物品
        if (block.getType() != Material.TNT) {
            return;
        }
        // 关掉原版 TNT 掉落（普通 TNT），改掉自定义物品，防止误掉普通 TNT
        event.setDropItems(false);
        if (event.getPlayer().getGameMode() == GameMode.CREATIVE) {
            // 创造模式原版本就不掉落，这里再手动掉就是白送物品
            return;
        }
        ItemStack drop = plugin.items().create(type, 1);
        block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), drop);
    }

    private static boolean isCustomTnt(CustomItem type) {
        return type == CustomItem.HIGH_EXPLOSIVE_TNT || type == CustomItem.ACID_FOG_BOMB;
    }
}
