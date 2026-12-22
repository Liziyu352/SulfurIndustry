package net.liziyu352.sulfurindustry.gild;

import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.SulfurModule;

/**
 * 金汞齐镀金装备 + 铜汞齐抗腐蚀涂层模块。
 * 只依赖 core；事件处理全部在 {@link GildingListener}，标记读写集中在 {@link GildingItems}。
 */
public final class GildingModule implements SulfurModule {

    @Override
    public void register(SulfurIndustry plugin) {
        plugin.getServer().getPluginManager().registerEvents(new GildingListener(plugin), plugin);
        plugin.getLogger().info("Gilding module ready (anvil gilding, mercury stripping, copper coating)");
    }
}
