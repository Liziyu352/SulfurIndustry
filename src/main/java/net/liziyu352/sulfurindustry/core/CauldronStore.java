package net.liziyu352.sulfurindustry.core;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.bukkit.Location;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 炼药锅状态存储（跨模块共享）。
 * key 形如 "worldUuid;x;y;z"。state 与进度语义：
 * <ul>
 *   <li>MERCURY: 汞锅，progress 无用</li>
 *   <li>SULFUROUS: 亚硫酸锅，progress=氧化进度 0..3</li>
 *   <li>SULFURIC: 硫酸锅，progress=剩余瓶数</li>
 *   <li>H2S: 硫化氢水溶液锅，timestamp=装填时刻(ms)，超时挥发归 chem</li>
 *   <li>COPPER_AMALGAM: 镀铜涂层锅（简化：可反复使用，不消耗）</li>
 * </ul>
 * 持久化 cauldrons.json。
 */
public class CauldronStore {

    public enum State { MERCURY, SULFUROUS, SULFURIC, H2S, COPPER_AMALGAM }

    public record Entry(State state, int progress, long timestamp) { }

    private static final Gson GSON = new Gson();
    private static final Type SAVE_TYPE = new TypeToken<Map<String, Entry>>() { }.getType();

    private final JavaPlugin plugin;
    private final Map<String, Entry> data = new ConcurrentHashMap<>();

    public CauldronStore(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public static String keyOf(Location loc) {
        return loc.getWorld().getUID() + ";" + loc.getBlockX() + ";" + loc.getBlockY() + ";" + loc.getBlockZ();
    }

    public Entry get(String key) { return data.get(key); }

    public void set(String key, Entry entry) { data.put(key, entry); }

    public Entry remove(String key) { return data.remove(key); }

    public Map<String, Entry> snapshot() { return Map.copyOf(data); }

    public synchronized void save() {
        Path file = plugin.getDataFolder().toPath().resolve("cauldrons.json");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(data), StandardCharsets.UTF_8);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save cauldrons.json: " + e.getMessage());
        }
    }

    public synchronized void load() {
        Path file = plugin.getDataFolder().toPath().resolve("cauldrons.json");
        if (!Files.exists(file)) {
            return;
        }
        try {
            Map<String, Entry> loaded = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), SAVE_TYPE);
            if (loaded != null) {
                data.putAll(loaded);
                plugin.getLogger().info("Loaded " + loaded.size() + " cauldron states");
            }
        } catch (IOException | com.google.gson.JsonParseException e) {
            plugin.getLogger().severe("Failed to load cauldrons.json: " + e.getMessage());
        }
    }
}
