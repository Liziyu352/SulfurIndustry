package net.liziyu352.sulfurindustry.core;

import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 配置读取层：所有模块经此取配置，不直接摸 plugin.getConfig()。 */
public class ConfigManager {

    /** 安全区：radius 半径（区块单位）内的区块永不下酸雨 */
    public record SafeZone(String world, int cx, int cz, int radius) { }

    private final JavaPlugin plugin;

    public ConfigManager(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public int getInt(String path, int def) {
        return plugin.getConfig().getInt(path, def);
    }

    public double getDouble(String path, double def) {
        return plugin.getConfig().getDouble(path, def);
    }

    public boolean getBoolean(String path, boolean def) {
        return plugin.getConfig().getBoolean(path, def);
    }

    public int rainThreshold() {
        return getInt("acid.rain-threshold", 25);
    }

    public List<SafeZone> getSafeZones() {
        List<SafeZone> zones = new ArrayList<>();
        for (Map<?, ?> m : plugin.getConfig().getMapList("acid.safe-zones")) {
            try {
                zones.add(new SafeZone(
                        String.valueOf(m.get("world")),
                        asInt(m.get("cx")),
                        asInt(m.get("cz")),
                        asInt(m.get("radius"))));
            } catch (NumberFormatException e) {
                plugin.getLogger().warning("Invalid safe-zone entry skipped: " + m);
            }
        }
        return zones;
    }

    private static int asInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return Integer.parseInt(String.valueOf(value));
    }

    public void reload() {
        plugin.reloadConfig();
    }
}
