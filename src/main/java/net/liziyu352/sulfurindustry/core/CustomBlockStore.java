package net.liziyu352.sulfurindustry.core;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.bukkit.block.Block;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 自定义方块的位置登记表（硫磺块/强力硫磺块/丹砂矿石/高爆TNT/酸雾弹）。
 *
 * <p>hack：Bukkit 的普通 Block 没有 PersistentDataContainer（TileState 只覆盖
 * 容器类方块），所以自定义方块身份由本表以 JSON 全量持久化到
 * blockstore.json，内存中全量常驻。第一版接受内存开销；规模失控时再分
 * chunk 文件懒加载。已标注于 docs/hacks.md。</p>
 */
public class CustomBlockStore {

    private static final Gson GSON = new Gson();
    private static final Type SAVE_TYPE = new TypeToken<List<Entry>>() { }.getType();

    /** 持久化条目（JSON 行） */
    public record Entry(String world, int x, int y, int z, String item) { }

    private final JavaPlugin plugin;
    /** worldUuid -> (chunkKey -> (posKey -> item)) */
    private final Map<UUID, Map<Long, Map<Long, CustomItem>>> data = new ConcurrentHashMap<>();

    public CustomBlockStore(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    /** 绝对坐标打包（参考 Minecraft BlockPos：x/z 取低 26 位，y+512 取低 12 位） */
    public static long posKey(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | ((long) (y + 512) & 0xFFFL);
    }

    /** 登记一个自定义方块（放置时调用）。 */
    public void mark(Block block, CustomItem item) {
        Location loc = block.getLocation();
        data
                .computeIfAbsent(loc.getWorld().getUID(), k -> new ConcurrentHashMap<>())
                .computeIfAbsent(chunkKey(loc.getBlockX() >> 4, loc.getBlockZ() >> 4), k -> new ConcurrentHashMap<>())
                .put(posKey(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()), item);
    }

    /** 查询方块身份；非自定义方块返回 null。 */
    public CustomItem typeAt(Block block) {
        Location loc = block.getLocation();
        Map<Long, Map<Long, CustomItem>> worldData = data.get(loc.getWorld().getUID());
        if (worldData == null) {
            return null;
        }
        Map<Long, CustomItem> chunkData = worldData.get(chunkKey(loc.getBlockX() >> 4, loc.getBlockZ() >> 4));
        if (chunkData == null) {
            return null;
        }
        return chunkData.get(posKey(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()));
    }

    /** 注销（方块被破坏/位移时调用），返回被注销的身份。 */
    public CustomItem unmark(Block block) {
        Location loc = block.getLocation();
        Map<Long, Map<Long, CustomItem>> worldData = data.get(loc.getWorld().getUID());
        if (worldData == null) {
            return null;
        }
        Map<Long, CustomItem> chunkData = worldData.get(chunkKey(loc.getBlockX() >> 4, loc.getBlockZ() >> 4));
        if (chunkData == null) {
            return null;
        }
        return chunkData.remove(posKey(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()));
    }

    /** 供世界生成模块检查某区块是否已生成过（避免重复 populator）。 */
    public boolean hasCustomBlocks(World world, int cx, int cz) {
        Map<Long, Map<Long, CustomItem>> worldData = data.get(world.getUID());
        return worldData != null && worldData.containsKey(chunkKey(cx, cz));
    }

    public synchronized void save() {
        Path file = plugin.getDataFolder().toPath().resolve("blockstore.json");
        List<Entry> list = new java.util.ArrayList<>();
        data.forEach((worldUuid, chunks) -> chunks.forEach((chunkK, blocks) -> blocks.forEach((posK, item) -> {
            int x = (int) ((posK >> 38) & 0x3FFFFFF);
            int z = (int) ((posK >> 12) & 0x3FFFFFF);
            int y = (int) (posK & 0xFFF) - 512;
            // 还原符号：低 26 位是补码形式
            if ((x & 0x2000000) != 0) x -= 0x4000000;
            if ((z & 0x2000000) != 0) z -= 0x4000000;
            list.add(new Entry(worldUuid.toString(), x, y, z, item.name()));
        })));
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(list), StandardCharsets.UTF_8);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save blockstore.json: " + e.getMessage());
        }
    }

    public synchronized void load() {
        Path file = plugin.getDataFolder().toPath().resolve("blockstore.json");
        if (!Files.exists(file)) {
            return;
        }
        try {
            List<Entry> list = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), SAVE_TYPE);
            if (list == null) {
                return;
            }
            for (Entry e : list) {
                CustomItem item;
                try {
                    item = CustomItem.valueOf(e.item());
                } catch (IllegalArgumentException ex) {
                    continue;
                }
                UUID uuid = UUID.fromString(e.world());
                long posK = posKey(e.x(), e.y(), e.z());
                data
                        .computeIfAbsent(uuid, k -> new ConcurrentHashMap<>())
                        .computeIfAbsent(chunkKey(e.x() >> 4, e.z() >> 4), k -> new ConcurrentHashMap<>())
                        .put(posK, item);
            }
            plugin.getLogger().info("Loaded " + list.size() + " custom blocks");
        } catch (IOException | com.google.gson.JsonParseException e) {
            plugin.getLogger().severe("Failed to load blockstore.json: " + e.getMessage());
        }
    }
}
