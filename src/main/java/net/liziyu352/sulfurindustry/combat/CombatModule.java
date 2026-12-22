package net.liziyu352.sulfurindustry.combat;

import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.SulfurModule;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.List;

/**
 * 战斗模块：高爆炸药 / 高爆 TNT / 酸雾弹的合成、方块身份跟踪与爆炸结算。
 */
public class CombatModule implements SulfurModule {

    private SulfurIndustry plugin;
    /**
     * hack：进行中的酸雾只放内存列表，不落盘。酸雾寿命只有几秒，重启丢失的代价可接受；
     * 落盘反而要处理区块卸载与离线时间推进。仅在主线程读写。
     */
    private final List<ActiveFog> activeFogs = new ArrayList<>();

    @Override
    public void register(SulfurIndustry plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(new CraftRecipes(plugin), plugin);
        Bukkit.getPluginManager().registerEvents(new TntListener(plugin, this), plugin);
        // 酸雾每 10 tick 结算一次：与配置的时长单位（tick）对齐，避免每 tick 扫实体
        new FogTask(plugin, this).runTaskTimer(plugin, 10L, 10L);
    }

    public List<ActiveFog> activeFogs() {
        return activeFogs;
    }

    /** 在爆炸位置登记一圈酸雾；立刻撒一次粒子，避免任务首次运行前（10 tick）没有视觉反馈。 */
    public void startFog(Location center) {
        int duration = plugin.config().getInt("combat.acid-fog-duration-ticks", 100);
        if (duration <= 0) {
            return;
        }
        Location loc = center.clone();
        activeFogs.add(new ActiveFog(loc, duration));
        World world = loc.getWorld();
        if (world != null) {
            FogTask.spawnParticles(world, loc, plugin.config().getDouble("combat.acid-fog-radius", 4.0));
        }
    }
}
