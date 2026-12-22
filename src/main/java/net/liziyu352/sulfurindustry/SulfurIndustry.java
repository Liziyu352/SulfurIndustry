package net.liziyu352.sulfurindustry;

import net.liziyu352.sulfurindustry.core.CauldronStore;
import net.liziyu352.sulfurindustry.core.ConfigManager;
import net.liziyu352.sulfurindustry.core.CustomBlockStore;
import net.liziyu352.sulfurindustry.core.ItemFactory;
import net.liziyu352.sulfurindustry.core.PollutionTracker;
import net.liziyu352.sulfurindustry.core.SulfurCommand;
import net.liziyu352.sulfurindustry.core.SulfurModule;
import net.liziyu352.sulfurindustry.brewing.BrewingModule;
import net.liziyu352.sulfurindustry.chem.ChemModule;
import net.liziyu352.sulfurindustry.combat.CombatModule;
import net.liziyu352.sulfurindustry.gild.GildingModule;
import net.liziyu352.sulfurindustry.weather.WeatherModule;
import net.liziyu352.sulfurindustry.world.WorldModule;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

/**
 * SulfurIndustry 主类。职责只有三件：初始化 core 服务、按固定顺序装配模块、
 * 注册主命令。模块之间互不依赖，一律走 core 提供的服务。
 */
public final class SulfurIndustry extends JavaPlugin {

    private ConfigManager configManager;
    private ItemFactory itemFactory;
    private CustomBlockStore blockStore;
    private PollutionTracker pollutionTracker;
    private CauldronStore cauldronStore;
    private final List<SulfurModule> modules = new ArrayList<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        configManager = new ConfigManager(this);
        itemFactory = new ItemFactory(this);
        blockStore = new CustomBlockStore(this);
        blockStore.load();
        pollutionTracker = new PollutionTracker(this);
        pollutionTracker.load();
        cauldronStore = new CauldronStore(this);
        cauldronStore.load();

        // 模块装配顺序固定；每个模块实现 SulfurModule，在 register 中完成自身注册。
        // 顺序说明：事件间没有先后依赖（各模块自行守卫自己的锅状态与 PDC 类型），
        // 列表顺序仅代表注册顺序；chem 管 H2S 锅，brewing 管其余四态锅，互不重叠。
        attachModule(new ChemModule());
        attachModule(new BrewingModule());
        attachModule(new WorldModule());
        attachModule(new WeatherModule());
        attachModule(new CombatModule());
        attachModule(new GildingModule());

        SulfurCommand sulfurCommand = new SulfurCommand(this);
        getCommand("sulfur").setExecutor(sulfurCommand);
        getCommand("sulfur").setTabCompleter(sulfurCommand);

        getLogger().info("SulfurIndustry enabled (" + modules.size() + " modules attached)");
    }

    @Override
    public void onDisable() {
        if (blockStore != null) {
            blockStore.save();
        }
        if (pollutionTracker != null) {
            pollutionTracker.save();
        }
        if (cauldronStore != null) {
            cauldronStore.save();
        }
    }

    /** 模块由主类统一登记，便于统计与后续生命周期管理。 */
    void attachModule(SulfurModule module) {
        module.register(this);
        modules.add(module);
    }

    public ConfigManager config() { return configManager; }
    public ItemFactory items() { return itemFactory; }
    public CustomBlockStore blocks() { return blockStore; }
    public PollutionTracker pollution() { return pollutionTracker; }
    public CauldronStore cauldrons() { return cauldronStore; }
}
