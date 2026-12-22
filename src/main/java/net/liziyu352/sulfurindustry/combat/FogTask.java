package net.liziyu352.sulfurindustry.combat;

import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.CorrosionRules;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Iterator;
import java.util.List;

/** 酸雾结算任务：每 10 tick 对范围内生物施加酸 debuff 并造成 0.5 点灼烧伤害（简化决策）。 */
public class FogTask extends BukkitRunnable {

    private static final double DAMAGE_PER_PULSE = 0.5;

    private final SulfurIndustry plugin;
    private final CombatModule module;

    public FogTask(SulfurIndustry plugin, CombatModule module) {
        this.plugin = plugin;
        this.module = module;
    }

    @Override
    public void run() {
        List<ActiveFog> fogs = module.activeFogs();
        if (fogs.isEmpty()) {
            return;
        }
        double radius = plugin.config().getDouble("combat.acid-fog-radius", 4.0);
        int debuffTicks = plugin.config().getInt("combat.acid-fog-duration-ticks", 100);
        Iterator<ActiveFog> it = fogs.iterator();
        while (it.hasNext()) {
            ActiveFog fog = it.next();
            Location center = fog.center();
            World world = center.getWorld();
            if (world == null) {
                it.remove();
                continue;
            }
            applyPulse(world, center, radius, debuffTicks);
            spawnParticles(world, center, radius);
            // 先结算再扣时长：初始时长 100 tick 时正好结算 10 次，而不是 9 次
            fog.consume(10);
            if (fog.ticksLeft() <= 0) {
                it.remove();
            }
        }
    }

    private void applyPulse(World world, Location center, double radius, int debuffTicks) {
        double radiusSq = radius * radius;
        for (Entity entity : world.getNearbyEntities(center, radius, radius, radius)) {
            if (!(entity instanceof LivingEntity living)) {
                continue;
            }
            if (living.isDead() || !living.isValid()) {
                continue;
            }
            if (living.getLocation().distanceSquared(center) > radiusSq) {
                continue;
            }
            // 全套抗酸盔甲（镀金/铜/金）按 core 共享规则免疫酸 debuff；灼烧伤害独立结算，不豁免
            if (!CorrosionRules.hasFullAcidProtection(living)) {
                CorrosionRules.applyAcidDebuff(living, debuffTicks, false);
            }
            living.damage(DAMAGE_PER_PULSE);
        }
    }

    /** 绿色酸雾粒子：REDSTONE 粒子用 DustOptions 指定颜色与尺寸。 */
    public static void spawnParticles(World world, Location center, double radius) {
        world.spawnParticle(Particle.REDSTONE, center.clone().add(0.0, 1.0, 0.0), 30,
                radius * 0.6, 0.8, radius * 0.6, 0.0, new Particle.DustOptions(Color.LIME, 1.5f));
    }
}
