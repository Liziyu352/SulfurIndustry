package net.liziyu352.sulfurindustry.core;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.bukkit.Chunk;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * 区块污染计数器（策划文档第六节）。
 * 每次炼汞/炼酸/燃烧硫磺/抛洒 H2S 都 add；达到阈值后由气象模块触发酸雨。
 *
 * <p>线程约定：所有方法仅允许主线程调用（Bukkit API 限制），持久化在
 * onDisable 与定时任务里做。持久化文件 pollution.json。</p>
 */
public class PollutionTracker {

    private static final Gson GSON = new Gson();
    private static final Type SAVE_TYPE = new TypeToken<Map<String, Integer>>() { }.getType();

    private final JavaPlugin plugin;
    /** key = worldUuid;cx;cz -> 污染值 */
    private final Map<String, Integer> pollution = new ConcurrentHashMap<>();
    /** 污染变化监听（key, 新值）——气象模块注册用于酸雨触发判断 */
    private final java.util.List<BiConsumer<String, Integer>> listeners = new java.util.ArrayList<>();

    public PollutionTracker(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public static String keyOf(Chunk chunk) {
        return chunk.getWorld().getUID() + ";" + chunk.getX() + ";" + chunk.getZ();
    }

    public void addListener(BiConsumer<String, Integer> listener) {
        listeners.add(listener);
    }

    public void add(Chunk chunk, int amount, String source) {
        if (amount == 0) {
            return;
        }
        String key = keyOf(chunk);
        int newValue = pollution.merge(key, amount, Integer::sum);
        // source 用于日志排查污染来源
        plugin.getLogger().fine("Pollution +" + amount + " (" + source + ") at " + key + " -> " + newValue);
        for (BiConsumer<String, Integer> l : listeners) {
            l.accept(key, newValue);
        }
    }

    public int get(Chunk chunk) {
        return pollution.getOrDefault(keyOf(chunk), 0);
    }

    public int get(String key) {
        return pollution.getOrDefault(key, 0);
    }

    public void set(String key, int value) {
        pollution.put(key, value);
    }

    /** 解析 "worldUuid;cx;cz" 回区块；世界或区块未加载时返回 null。 */
    public static Chunk chunkOf(String key) {
        String[] parts = key.split(";", 3);
        if (parts.length != 3) {
            return null;
        }
        org.bukkit.World world = org.bukkit.Bukkit.getWorld(UUID.fromString(parts[0]));
        if (world == null) {
            return null;
        }
        return world.getChunkAt(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
    }

    public void clear(Chunk chunk) {
        pollution.remove(keyOf(chunk));
    }

    public void clearAll() {
        pollution.clear();
    }

    public Map<String, Integer> snapshot() {
        return Map.copyOf(pollution);
    }

    public synchronized void save() {
        Path file = plugin.getDataFolder().toPath().resolve("pollution.json");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(pollution), StandardCharsets.UTF_8);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save pollution.json: " + e.getMessage());
        }
    }

    public synchronized void load() {
        Path file = plugin.getDataFolder().toPath().resolve("pollution.json");
        if (!Files.exists(file)) {
            return;
        }
        try {
            Map<String, Integer> loaded = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), SAVE_TYPE);
            if (loaded != null) {
                pollution.putAll(loaded);
                plugin.getLogger().info("Loaded pollution data for " + loaded.size() + " chunks");
            }
        } catch (IOException | com.google.gson.JsonParseException e) {
            plugin.getLogger().severe("Failed to load pollution.json: " + e.getMessage());
        }
    }
}
