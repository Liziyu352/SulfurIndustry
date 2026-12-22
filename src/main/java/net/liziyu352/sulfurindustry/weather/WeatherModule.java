package net.liziyu352.sulfurindustry.weather;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.ConfigManager;
import net.liziyu352.sulfurindustry.core.CorrosionRules;
import net.liziyu352.sulfurindustry.core.ItemKeys;
import net.liziyu352.sulfurindustry.core.SulfurModule;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * 气象模块：污染达标的区块在降雨时下酸雨（方块腐蚀 + 玩家 debuff）。
 *
 * <p>状态机：污染监听把达标且不在安全区的区块记入 eligible；WeatherChangeEvent
 * 转雨时把 eligible 中已加载的区块激活到 active；雨停时清空 active、把 eligible
 * 的污染计数清零并清空 eligible（设计：雨后 counter 清零）。</p>
 */
public class WeatherModule implements SulfurModule, Listener {

    private static final int ACID_TICK_PERIOD = 100;
    private static final int SAMPLES_PER_CHUNK = 8;
    private static final int DEBUFF_TICKS = 100;
    private static final Random RANDOM = new Random();

    private SulfurIndustry plugin;
    /** 污染达标、等待降雨的区块 key（worldUuid;cx;cz） */
    private final Set<String> eligible = new HashSet<>();
    /** 正在下酸雨的区块 key */
    private final Set<String> active = new HashSet<>();
    /** 已经发过「污染超标」提示的区块 key，防止每次污染增加都刷屏 */
    private final Set<String> notified = new HashSet<>();

    @Override
    public void register(SulfurIndustry plugin) {
        this.plugin = plugin;
        plugin.pollution().addListener(this::onPollutionChanged);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickAcidRain, ACID_TICK_PERIOD, ACID_TICK_PERIOD);
        plugin.getLogger().info("WeatherModule registered");
    }

    private void onPollutionChanged(String key, int value) {
        if (value < plugin.config().rainThreshold()) {
            return;
        }
        if (isSafeZone(key)) {
            return;
        }
        eligible.add(key);
        if (notified.contains(key)) {
            return;
        }
        Chunk chunk = loadedChunk(key);
        if (chunk == null) {
            // 区块此刻不在线，提示发不出去；不记入 notified，等下次污染增加再试
            return;
        }
        notified.add(key);
        for (Player player : chunk.getWorld().getPlayers()) {
            if (isInChunk(player, chunk)) {
                player.sendMessage(Component.text("该区域污染超标，即将迎来酸雨", NamedTextColor.RED));
            }
        }
    }

    @EventHandler
    public void onWeatherChange(WeatherChangeEvent event) {
        if (event.toWeatherState()) {
            for (String key : eligible) {
                if (isSafeZone(key)) {
                    continue;
                }
                if (loadedChunk(key) == null) {
                    continue;
                }
                active.add(key);
            }
        } else {
            // 设计：雨停即把本轮达标区块的污染计数清零，避免雨后立刻再次触发
            active.clear();
            for (String key : eligible) {
                plugin.pollution().set(key, 0);
            }
            eligible.clear();
            notified.clear();
        }
    }

    private void tickAcidRain() {
        if (active.isEmpty()) {
            return;
        }
        for (World world : Bukkit.getWorlds()) {
            if (!world.hasStorm()) {
                continue;
            }
            String prefix = world.getUID() + ";";
            for (String key : active) {
                if (!key.startsWith(prefix)) {
                    continue;
                }
                Chunk chunk = loadedChunk(key);
                if (chunk == null) {
                    // 未加载或世界不匹配：跳过但保留在 active，等区块重新加载后继续
                    continue;
                }
                corrodeChunk(chunk);
                applyDebuff(chunk);
            }
        }
    }

    private void corrodeChunk(Chunk chunk) {
        World world = chunk.getWorld();
        int baseX = chunk.getX() << 4;
        int baseZ = chunk.getZ() << 4;
        // hack：随机采样 8 列近似「暴露在雨中的方块」，不做整区块逐块扫描；
        // 代价是漏掉部分可腐蚀方块，但每 100 tick 只做 8 次高度查询，性能可控。
        for (int i = 0; i < SAMPLES_PER_CHUNK; i++) {
            int x = baseX + RANDOM.nextInt(16);
            int z = baseZ + RANDOM.nextInt(16);
            int y = world.getHighestBlockYAt(x, z);
            Block block = world.getBlockAt(x, y, z);
            while (y > world.getMinHeight() && block.getType().isAir()) {
                y--;
                block = world.getBlockAt(x, y, z);
            }
            BlockState state = block.getState();
            // 铜汞齐涂层方块免疫酸雨（涂层存在 TileState 的 PDC 上；gild 模块写入 BYTE=1，读取类型必须一致）
            if (state instanceof TileState tile
                    && tile.getPersistentDataContainer().has(ItemKeys.BLOCK_COATED, PersistentDataType.BYTE)) {
                continue;
            }
            Material result = CorrosionRules.corrodeResult(block.getType());
            if (result == null) {
                continue;
            }
            if (plugin.blocks().typeAt(block) != null) {
                // 登记表与真实方块保持同步：方块被酸改型后注销旧身份
                plugin.blocks().unmark(block);
            }
            block.setType(result, false);
        }
    }

    private void applyDebuff(Chunk chunk) {
        World world = chunk.getWorld();
        for (Player player : world.getPlayers()) {
            if (!isInChunk(player, chunk)) {
                continue;
            }
            CorrosionRules.applyAcidDebuff(player, DEBUFF_TICKS, false);
            Location loc = player.getLocation();
            world.spawnParticle(Particle.SLIME, loc.clone().add(0, 1.0, 0), 3, 0.3, 0.4, 0.3);
        }
    }

    private boolean isInChunk(Player player, Chunk chunk) {
        Location loc = player.getLocation();
        return (loc.getBlockX() >> 4) == chunk.getX() && (loc.getBlockZ() >> 4) == chunk.getZ();
    }

    /**
     * 把 key 解析为已加载的区块；未加载/世界不存在返回 null。
     * hack：PollutionTracker.chunkOf 内部用 getChunkAt，会顺带加载区块，
     * 所以这里先自己解析并检查 isChunkLoaded，确认已加载才取区块。
     */
    private Chunk loadedChunk(String key) {
        String[] parts = key.split(";", 3);
        if (parts.length != 3) {
            return null;
        }
        World world;
        int cx;
        int cz;
        try {
            world = Bukkit.getWorld(UUID.fromString(parts[0]));
            cx = Integer.parseInt(parts[1]);
            cz = Integer.parseInt(parts[2]);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (world == null || !world.isChunkLoaded(cx, cz)) {
            return null;
        }
        return world.getChunkAt(cx, cz);
    }

    /** 安全区：世界名一致且与安全区中心的 Chebyshev 距离 <= radius。 */
    private boolean isSafeZone(String key) {
        String[] parts = key.split(";", 3);
        if (parts.length != 3) {
            return false;
        }
        World world;
        int cx;
        int cz;
        try {
            world = Bukkit.getWorld(UUID.fromString(parts[0]));
            cx = Integer.parseInt(parts[1]);
            cz = Integer.parseInt(parts[2]);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (world == null) {
            return false;
        }
        for (ConfigManager.SafeZone zone : plugin.config().getSafeZones()) {
            if (!zone.world().equals(world.getName())) {
                continue;
            }
            int distance = Math.max(Math.abs(cx - zone.cx()), Math.abs(cz - zone.cz()));
            if (distance <= zone.radius()) {
                return true;
            }
        }
        return false;
    }
}