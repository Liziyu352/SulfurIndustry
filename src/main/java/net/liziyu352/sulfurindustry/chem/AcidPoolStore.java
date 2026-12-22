package net.liziyu352.sulfurindustry.chem;

import org.bukkit.Location;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 酸池位置登记表（仅内存）。
 *
 * <p>hack：酸池不是原版方块，也不落盘。它只是一个「持续腐蚀几次就消失」的输出触发器，
 * 每次腐蚀都通过真实 setType 改造世界方块，所以没有需要持久化的方块体积。代价：重启/
 * 崩服后未耗尽的酸池直接消失（玩家可借重启清场，也损失少量酸）；换来的是不必为临时
 * 区域改动维护落盘、区块卸载同步与过期清理。若未来要持久化，应按 worldUuid;x;y;z
 * 落盘并在任务里校验区块加载后再处理。</p>
 *
 * <p>线程约定：只在主线程（事件与定时任务）读写，与 Bukkit 方块 API 同线程。</p>
 */
public final class AcidPoolStore {

    /** 单个酸池。createdTick 仅作调试记录，corrodesLeft 是后续 200 tick 周期还会腐蚀几次。 */
    public static final class Pool {
        private final Location location;
        private final long createdTick;
        private int corrodesLeft;

        private Pool(Location location, long createdTick, int corrodesLeft) {
            this.location = location;
            this.createdTick = createdTick;
            this.corrodesLeft = corrodesLeft;
        }

        public Location location() { return location; }
        public long createdTick() { return createdTick; }
        public int corrodesLeft() { return corrodesLeft; }
        void decrement() { corrodesLeft--; }
    }

    /** 方块坐标 key（与 CauldronStore.keyOf 同格式，但本模块不 import 对方的存储类）。 */
    private final Map<String, Pool> pools = new LinkedHashMap<>();

    public static String keyOf(Location loc) {
        return loc.getWorld().getUID() + ";" + loc.getBlockX() + ";" + loc.getBlockY() + ";" + loc.getBlockZ();
    }

    /** 同一位置再次倒酸覆盖旧池并重置次数：叠两个池只在视觉上相同，叠加次数会让一个格子过强。 */
    public void put(Location blockLocation, int corrodesLeft) {
        Location copy = new Location(blockLocation.getWorld(),
                blockLocation.getBlockX(), blockLocation.getBlockY(), blockLocation.getBlockZ());
        long tick = copy.getWorld() != null ? copy.getWorld().getFullTime() : 0L;
        pools.put(keyOf(copy), new Pool(copy, tick, corrodesLeft));
    }

    /** 快照遍历：调用方在遍历时可以安全地 remove。 */
    public List<Pool> all() {
        return new ArrayList<>(pools.values());
    }

    public void remove(Pool pool) {
        pools.remove(keyOf(pool.location()));
    }

    public int size() { return pools.size(); }
}
