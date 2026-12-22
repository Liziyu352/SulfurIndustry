package net.liziyu352.sulfurindustry.world;

import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.CustomItem;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.Random;

/**
 * 硫磺矿脉与硫磺池的实际写入逻辑（WorldModule 在区块加载时调用）。
 *
 * <p>简化决策：不探测真实洞穴系统，直接在 Y 40~55 的石头层里替换 STONE。
 * 理由：该高度段在主世界几乎全是石头/深板岩，探测洞穴要额外读方块，收益不抵成本。</p>
 */
final class VeinGenerator {

    private static final int MIN_Y = 40;
    private static final int MAX_Y = 55;
    private static final double SULFUR_RATIO = 0.8;
    private static final Random RANDOM = new Random();

    private VeinGenerator() { }

    static void generate(Chunk chunk, SulfurIndustry plugin) {
        World world = chunk.getWorld();
        int veins = Math.max(0, plugin.config().getInt("world.veins-per-chunk", 2));
        int veinSize = Math.max(1, plugin.config().getInt("world.vein-size", 6));
        double poolChance = plugin.config().getDouble("world.pool-chance", 0.30);
        int baseX = chunk.getX() << 4;
        int baseZ = chunk.getZ() << 4;

        boolean anyPlaced = false;
        int lastX = 0;
        int lastY = MIN_Y;
        int lastZ = 0;
        for (int v = 0; v < veins; v++) {
            int lx = RANDOM.nextInt(16);
            int lz = RANDOM.nextInt(16);
            int y = MIN_Y + RANDOM.nextInt(MAX_Y - MIN_Y + 1);
            for (int i = 0; i < veinSize; i++) {
                Block block = world.getBlockAt(baseX + lx, y, baseZ + lz);
                // 只替换石头：不覆盖洞穴空气、泥土、水，也顺带避开已有自定义方块
                if (block.getType() == Material.STONE) {
                    CustomItem item = RANDOM.nextDouble() < SULFUR_RATIO
                            ? CustomItem.SULFUR_BLOCK : CustomItem.CINNABAR_ORE;
                    block.setType(item.base(), false);
                    plugin.blocks().mark(block, item);
                    anyPlaced = true;
                    lastX = lx;
                    lastY = y;
                    lastZ = lz;
                }
                // 随机游走：在 26 邻域里挑一步，夹回区块内与目标高度带内
                lx = clamp(lx + RANDOM.nextInt(3) - 1, 0, 15);
                lz = clamp(lz + RANDOM.nextInt(3) - 1, 0, 15);
                y = clamp(y + RANDOM.nextInt(3) - 1, MIN_Y, MAX_Y);
            }
        }
        if (anyPlaced && RANDOM.nextDouble() < poolChance) {
            placePool(world, baseX, baseZ, lastX, lastY, lastZ, plugin);
        }
        plugin.getLogger().fine("Generated sulfur veins in chunk "
                + chunk.getX() + "," + chunk.getZ() + " of " + world.getName());
    }

    private static void placePool(World world, int baseX, int baseZ, int lx, int ly, int lz, SulfurIndustry plugin) {
        // hack：2x2 池子可能跨区块边界，夹在区块内（lx/lz <= 14），
        // 避免为了补全池子去加载/修改相邻区块。代价：靠边的池子位置偏移 1~2 格。
        int px = clamp(lx, 0, 14);
        int pz = clamp(lz, 0, 14);
        int y = clamp(ly, MIN_Y, MAX_Y);
        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                Block pool = world.getBlockAt(baseX + px + dx, y, baseZ + pz + dz);
                pool.setType(CustomItem.STRONG_SULFUR_BLOCK.base(), false);
                plugin.blocks().mark(pool, CustomItem.STRONG_SULFUR_BLOCK);
                // 正上方放水源（不施加物理更新，避免水流扩散触发连锁方块更新）
                Block water = world.getBlockAt(baseX + px + dx, y + 1, baseZ + pz + dz);
                water.setType(Material.WATER, false);
            }
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}