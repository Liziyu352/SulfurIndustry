package net.liziyu352.sulfurindustry.combat;

import org.bukkit.Location;

/** 一个进行中的酸雾实例：中心位置 + 剩余 tick 数（只在主线程读写）。 */
public final class ActiveFog {

    private final Location center;
    private int ticksLeft;

    public ActiveFog(Location center, int ticksLeft) {
        this.center = center.clone();
        this.ticksLeft = ticksLeft;
    }

    public Location center() {
        return center.clone();
    }

    public int ticksLeft() {
        return ticksLeft;
    }

    public void consume(int ticks) {
        ticksLeft -= ticks;
    }
}
