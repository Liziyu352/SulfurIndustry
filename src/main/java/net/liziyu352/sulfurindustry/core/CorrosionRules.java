package net.liziyu352.sulfurindustry.core;

import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.List;

/**
 * 酸腐蚀规则（跨模块共享：chem 酸池 / combat 酸雾 / weather 酸雨统一走这里）。
 * 与设计文稿「腐蚀方块」对齐：草方块变泥土；铁质方块与生物类材料消失；
 * 氧化铜除锈为对应未氧化形态（无视涂蜡）；涂层方块（BLOCK_COATED）由调用方先查 PDC。
 */
public final class CorrosionRules {

    private CorrosionRules() { }

    /** 生物类材料关键字（material 名包含即算有机，会被酸直接腐蚀掉） */
    private static final List<String> ORGANIC_KEYWORDS = List.of(
            "WOOD", "PLANKS", "LEAVES", "LOG", "SAPLING", "PLANT", "FLOWER",
            "WOOL", "CARPET", "MOSS", "HAY", "BAMBOO", "BOOKSHELF", "CROP",
            "WHEAT", "CARROT", "POTATO", "BEETROOT", "SUGAR_CANE", "CACTUS",
            "PUMPKIN", "MELON", "VINE", "LILY", "AZALEA", "FERN", "BUSH",
            "DOOR", "TRAPDOOR", "FENCE", "BOAT", "SIGN", "BANNER", "SHULKER_BOX");

    /** 判断方块是否会被酸腐蚀（不含涂层判定）。返回腐蚀结果：AIR=消失，其它=变身，null=免疫。 */
    public static Material corrodeResult(Material material) {
        if (material == null || !material.isBlock()) {
            return null;
        }
        String name = material.name();
        // 草方块 → 泥土（特判，避免被有机关键字误吞）
        if (material == Material.GRASS_BLOCK) {
            return Material.DIRT;
        }
        // 氧化铜除锈（无视涂蜡）
        Material deoxidized = copperDeoxidize(material);
        if (deoxidized != null) {
            return deoxidized;
        }
        // 铁质方块（矿石除外）→ 消失
        if (name.contains("IRON") && !name.contains("IRON_ORE")) {
            return Material.AIR;
        }
        // 生物类材料 → 消失
        for (String kw : ORGANIC_KEYWORDS) {
            if (name.contains(kw)) {
                return Material.AIR;
            }
        }
        return null;
    }

    /**
     * 铜除锈映射：OXIDIZED_/WEATHERED_/EXPOSED_ 前缀剥离（WAXED_ 前缀保留，即蜡挡不住除锈）。
     * 已是干净铜则返回 null。
     */
    public static Material copperDeoxidize(Material material) {
        String name = material.name();
        String stripped = name.replaceFirst("OXIDIZED_|WEATHERED_|EXPOSED_", "");
        if (stripped.equals(name) || !stripped.contains("COPPER")) {
            return null;
        }
        try {
            return Material.valueOf(stripped);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 单件装备是否抗酸：镀金 / 铜 / 金（设计文稿：铜制和金制物品不受任何影响）。 */
    public static boolean isAcidImmune(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return false;
        }
        Material type = stack.getType();
        if (type.name().contains("COPPER") || type.name().contains("GOLDEN")) {
            return true;
        }
        return stack.hasItemMeta() && stack.getItemMeta().getPersistentDataContainer()
                .has(ItemKeys.GILDED, org.bukkit.persistence.PersistentDataType.BYTE);
    }

    /** 全套 4 件盔甲均抗酸时免疫酸 debuff（决策：逐件镀金，全套抗酸才免 debuff）。 */
    public static boolean hasFullAcidProtection(LivingEntity entity) {
        EntityEquipment equip = entity.getEquipment();
        if (equip == null) {
            return false;
        }
        for (ItemStack piece : new ItemStack[]{equip.getHelmet(), equip.getChestplate(), equip.getLeggings(), equip.getBoots()}) {
            if (!isAcidImmune(piece)) {
                return false;
            }
        }
        return true;
    }

    /** 酸系 debuff：虚弱+反胃+缓慢；hunger=true 追加饥饿（文稿：硫酸瓶含饥饿）。 */
    public static void applyAcidDebuff(LivingEntity entity, int durationTicks, boolean hunger) {
        entity.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, durationTicks, 0));
        entity.addPotionEffect(new PotionEffect(PotionEffectType.CONFUSION, durationTicks, 0));
        entity.addPotionEffect(new PotionEffect(PotionEffectType.SLOW, durationTicks, 0));
        if (hunger) {
            entity.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, durationTicks, 0));
        }
    }

    /** H2S debuff：伤害由调用方结算；此处追加失明（比酸多一档）。 */
    public static void applyH2sDebuff(LivingEntity entity, int durationTicks) {
        entity.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, Math.max(durationTicks, 160), 0));
        applyAcidDebuff(entity, durationTicks, true);
    }

    /** 扣盔甲耐久（跳过抗酸件）。acidDps 由 config 提供。 */
    public static void damageArmor(LivingEntity entity, double damage) {
        EntityEquipment equip = entity.getEquipment();
        if (equip == null || damage <= 0) {
            return;
        }
        for (ItemStack piece : new ItemStack[]{equip.getHelmet(), equip.getChestplate(), equip.getLeggings(), equip.getBoots()}) {
            if (piece == null || piece.getType().isAir()) {
                continue;
            }
            if (isAcidImmune(piece)) {
                continue;
            }
            if (piece.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable damageable) {
                damageable.setDamage(damageable.getDamage() + (int) Math.ceil(damage));
                piece.setItemMeta(damageable);
            }
        }
    }
}
