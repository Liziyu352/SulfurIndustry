package net.liziyu352.sulfurindustry.world;

import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.CustomItem;
import net.liziyu352.sulfurindustry.core.ItemFactory;
import net.liziyu352.sulfurindustry.core.SulfurModule;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.VillagerReplenishTradeEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 世界生成模块：硫磺洞穴（矿脉 + 硫磺池）、硫磺洞穴不刷怪、牧师交易补充。
 *
 * <p>hack：为什么放弃 BlockPopulator 而改用 ChunkLoadEvent？
 * 运行时无法给已加载的世界挂载自定义 populator（需要重启并在 world 配置里绑定生成器），
 * 而自定义 ChunkGenerator 会接管整个世界的地形生成，代价远大于收益。
 * 因此改用 ChunkLoadEvent 在区块加载后直接改写方块。</p>
 *
 * <p>代价与窗口：区块刚加载即修改会阻塞加载线程/主线程一小段时间（每区块最多
 * veins-per-chunk * vein-size 次方块写入，默认 12 次），且只在区块首次加载时有机会生成；
 * 用 processed 集合防止同一会话内重复进入，用 CustomBlockStore.hasCustomBlocks
 * 防止重启后对已生成区块重复生成。</p>
 */
public class WorldModule implements SulfurModule, Listener {

    private SulfurIndustry plugin;
    /** 本会话内已处理过的区块（worldUuid;cx;cz）——即使生成结果为空也不重复尝试 */
    private final Set<String> processed = ConcurrentHashMap.newKeySet();

    @Override
    public void register(SulfurIndustry plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        plugin.getLogger().info("WorldModule registered");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        World world = chunk.getWorld();
        if (world.getEnvironment() != World.Environment.NORMAL) {
            return;
        }
        if (!plugin.config().getBoolean("world.gen-enabled", true)) {
            return;
        }
        if (plugin.blocks().hasCustomBlocks(world, chunk.getX(), chunk.getZ())) {
            return;
        }
        double chance = plugin.config().getDouble("world.chunk-chance", 0.30);
        if (Math.random() >= chance) {
            return;
        }
        if (!Bukkit.isPrimaryThread()) {
            // hack：区块加载事件可能落在非主线程，Bukkit 方块 API 只能主线程调用，
            // 因此切回主线程再改；代价是窗口期内区块可能已被卸载，需在 tryGenerate 里复查。
            Bukkit.getScheduler().runTask(plugin, () -> tryGenerate(chunk));
            return;
        }
        tryGenerate(chunk);
    }

    private void tryGenerate(Chunk chunk) {
        World world = chunk.getWorld();
        if (!world.isChunkLoaded(chunk.getX(), chunk.getZ())) {
            return;
        }
        if (!plugin.config().getBoolean("world.gen-enabled", true)) {
            return;
        }
        if (plugin.blocks().hasCustomBlocks(world, chunk.getX(), chunk.getZ())) {
            return;
        }
        String key = world.getUID() + ";" + chunk.getX() + ";" + chunk.getZ();
        // 防重复：hasCustomBlocks 只在成功写入方块后才有记录，空结果或并发加载时靠本集合兜底
        if (!processed.add(key)) {
            return;
        }
        VeinGenerator.generate(chunk, plugin);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.NATURAL) {
            return;
        }
        Location loc = event.getEntity().getLocation();
        // 直接算区块坐标，避免 getChunk() 触发区块加载
        int cx = loc.getBlockX() >> 4;
        int cz = loc.getBlockZ() >> 4;
        if (plugin.blocks().hasCustomBlocks(loc.getWorld(), cx, cz)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onVillagerReplenish(VillagerReplenishTradeEvent event) {
        AbstractVillager villager = event.getEntity();
        if (!(villager instanceof Villager v) || v.getProfession() != Villager.Profession.CLERIC) {
            return;
        }
        if (Math.random() >= 0.30) {
            return;
        }
        List<MerchantRecipe> recipes = new ArrayList<>(villager.getRecipes());
        // 补货事件会反复触发：已有补充交易时不重复追加，否则交易列表无限膨胀
        for (MerchantRecipe recipe : recipes) {
            if (isReplenishRecipe(recipe)) {
                return;
            }
        }
        ItemFactory items = plugin.items();
        MerchantRecipe powderToEmerald = new MerchantRecipe(new ItemStack(Material.EMERALD, 1), 0);
        powderToEmerald.addIngredient(items.create(CustomItem.SULFUR_POWDER, 10));
        powderToEmerald.setMaxUses(4);
        MerchantRecipe emeraldToCinnabar = new MerchantRecipe(items.create(CustomItem.CINNABAR_BUCKET, 1), 0);
        emeraldToCinnabar.addIngredient(new ItemStack(Material.EMERALD, 3));
        emeraldToCinnabar.setMaxUses(4);
        recipes.add(powderToEmerald);
        recipes.add(emeraldToCinnabar);
        villager.setRecipes(recipes);
        plugin.getLogger().fine("Added sulfur replenish trades to cleric at " + v.getLocation());
    }

    private boolean isReplenishRecipe(MerchantRecipe recipe) {
        if (plugin.items().getCustomItem(recipe.getResult()) == CustomItem.CINNABAR_BUCKET) {
            return true;
        }
        for (ItemStack ingredient : recipe.getIngredients()) {
            if (plugin.items().getCustomItem(ingredient) == CustomItem.SULFUR_POWDER) {
                return true;
            }
        }
        return false;
    }
}