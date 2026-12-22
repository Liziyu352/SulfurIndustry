package net.liziyu352.sulfurindustry.core;

import org.bukkit.NamespacedKey;

/** 全插件共用的 NamespacedKey 常量。 */
public final class ItemKeys {

    public static final String NAMESPACE = "sulfurindustry";

    /** ItemStack PDC：值为 CustomItem 的枚举名 */
    public static final NamespacedKey CUSTOM_ITEM = new NamespacedKey(NAMESPACE, "custom_item");

    /** 实体 PDC：标记投掷物来源（硫酸瓶/氢硫酸瓶），用于命中结算 */
    public static final NamespacedKey THROWN_CHEMICAL = new NamespacedKey(NAMESPACE, "thrown_chemical");

    /** TileState PDC：铜汞齐防腐涂层标记，值恒为 "coated" */
    public static final NamespacedKey BLOCK_COATED = new NamespacedKey(NAMESPACE, "block_coated");

    /** ItemStack PDC：镀金标记，值恒为 "gilded" */
    public static final NamespacedKey GILDED = new NamespacedKey(NAMESPACE, "gilded");

    private ItemKeys() { }
}
