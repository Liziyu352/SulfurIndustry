package net.liziyu352.sulfurindustry.core;

import net.liziyu352.sulfurindustry.SulfurIndustry;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

/** 自定义物品的构造与识别（唯一权威入口）。 */
public class ItemFactory {

    private final SulfurIndustry plugin;

    public ItemFactory(SulfurIndustry plugin) {
        this.plugin = plugin;
    }

    public SulfurIndustry plugin() { return plugin; }

    public ItemStack create(CustomItem item) {
        return create(item, 1);
    }

    public ItemStack create(CustomItem item, int amount) {
        ItemStack stack = new ItemStack(item.base(), Math.max(1, amount));
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            // 覆盖不到的基底（理论上不发生），退化为裸物品
            return stack;
        }
        meta.getPersistentDataContainer().set(ItemKeys.CUSTOM_ITEM, PersistentDataType.STRING, item.name());
        meta.displayName(Component.text(item.display())
                .decoration(TextDecoration.ITALIC, false)
                .color(NamedTextColor.WHITE));
        if (item.lore() != null) {
            meta.lore(List.of(Component.text(item.lore())
                    .decoration(TextDecoration.ITALIC, false)
                    .color(NamedTextColor.GRAY)));
        }
        meta.setCustomModelData(item.modelData());
        if (meta instanceof PotionMeta pm && item.color() != null) {
            pm.setColor(item.color());
        }
        stack.setItemMeta(meta);
        return stack;
    }

    /** 识别自定义物品；非自定义返回 null。 */
    public CustomItem getCustomItem(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return null;
        }
        String id = meta.getPersistentDataContainer().get(ItemKeys.CUSTOM_ITEM, PersistentDataType.STRING);
        if (id == null) {
            return null;
        }
        try {
            return CustomItem.valueOf(id);
        } catch (IllegalArgumentException e) {
            // 未知 id（旧版本残留），按非自定义处理
            return null;
        }
    }

    public boolean isCustom(ItemStack stack) {
        return getCustomItem(stack) != null;
    }
}
