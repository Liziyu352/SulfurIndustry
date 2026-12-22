package net.liziyu352.sulfurindustry.gild;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.liziyu352.sulfurindustry.core.ItemKeys;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * 镀金/镀铜的 ItemStack 标记读写。
 * 所有标记都走 PDC 的 BYTE 类型（存在即真），与核心 ItemKeys 的键配套；
 * lore 只是给玩家看的说明，不作为判定依据（洗镀除外，按文案匹配删行）。
 */
final class GildingItems {

    /** 镀金 lore 文案；洗镀时按关键字「镀金」匹配，故文案中必须保留这两个字。 */
    static final String GILD_LORE = "镀金 · 免疫酸 · 不可修复或附魔（可用汞洗去镀层）";
    /** 镀铜涂层 lore 文案。 */
    static final String COAT_LORE = "镀铜涂层 · 抗酸腐蚀";
    /** 洗镀时用于识别镀金 lore 行的关键字。 */
    private static final String GILD_MARK = "镀金";

    private GildingItems() { }

    /** 物品是否带有镀金标记。null 与 AIR 一律视为否。 */
    static boolean isGilded(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        return meta != null
                && meta.getPersistentDataContainer().has(ItemKeys.GILDED, PersistentDataType.BYTE);
    }

    /** 物品是否带有镀铜涂层标记（方块被再次掉落时据此避免重复镀层）。 */
    static boolean isCoated(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        return meta != null
                && meta.getPersistentDataContainer().has(ItemKeys.BLOCK_COATED, PersistentDataType.BYTE);
    }

    /**
     * 返回镀金后的副本：设置 GILDED 标记并追加灰字 lore。
     * 调用方需先排除已镀金物品，否则 lore 会重复叠加。
     */
    static ItemStack gilded(ItemStack source) {
        ItemStack result = source.clone();
        ItemMeta meta = result.getItemMeta();
        if (meta == null) {
            // 覆盖不到的基底（理论上不发生），退化为原物品副本
            return result;
        }
        meta.getPersistentDataContainer().set(ItemKeys.GILDED, PersistentDataType.BYTE, (byte) 1);
        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        lore.add(Component.text(GILD_LORE)
                .color(NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        result.setItemMeta(meta);
        return result;
    }

    /** 返回洗去镀层后的副本：移除 GILDED 标记，并删掉所有含「镀金」的 lore 行。 */
    static ItemStack stripped(ItemStack source) {
        ItemStack result = source.clone();
        ItemMeta meta = result.getItemMeta();
        if (meta == null) {
            return result;
        }
        meta.getPersistentDataContainer().remove(ItemKeys.GILDED);
        List<Component> lore = meta.lore();
        if (lore != null) {
            List<Component> kept = new ArrayList<>(lore.size());
            for (Component line : lore) {
                String plain = PlainTextComponentSerializer.plainText().serialize(line);
                if (!plain.contains(GILD_MARK)) {
                    kept.add(line);
                }
            }
            // 删空后置 null 以清除 lore 组件，避免留下空列表
            meta.lore(kept.isEmpty() ? null : kept);
        }
        result.setItemMeta(meta);
        return result;
    }

    /**
     * 构造镀铜涂层物品：同 material、同数量，重建 ItemMeta。
     * 简化：不保留源物品其它 meta/附魔——可腐蚀方块都是纯方块，额外 meta 无意义；
     * 且一次性涂层用一张 lore 表达即可。
     */
    static ItemStack coatedItem(ItemStack source) {
        ItemStack result = new ItemStack(source.getType(), source.getAmount());
        ItemMeta meta = result.getItemMeta();
        if (meta == null) {
            return result;
        }
        meta.getPersistentDataContainer().set(ItemKeys.BLOCK_COATED, PersistentDataType.BYTE, (byte) 1);
        meta.lore(List.of(Component.text(COAT_LORE)
                .color(NamedTextColor.BLUE)
                .decoration(TextDecoration.ITALIC, false)));
        result.setItemMeta(meta);
        return result;
    }
}
