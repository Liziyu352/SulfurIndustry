package net.liziyu352.sulfurindustry.core;

import org.bukkit.Color;
import org.bukkit.Material;

/**
 * 全部自定义物品/方块的总清单（策划文档第三、六节的实体化）。
 *
 * <p>isBlock=true 的条目放置后由 CustomBlockStore 记录位置——放置后它们
 * 就是原版物料方块，靠插件数据区分身份。</p>
 *
 * <p>hack：Spigot/Paper 1.20.4 无法注册全新的物品/方块类型，因此所有自定义条目
 * 都用「原版 Material + PersistentDataContainer 标记 + CustomModelData」实现，
 * 外观交给可选资源包；含 PDC 的物品不参与原版配方/酿造判定（由各模块拦截，
 * 见 docs/hacks.md）。</p>
 */
public enum CustomItem {

    SULFUR_POWDER(Material.YELLOW_DYE, "硫磺粉", false, null,
            "硫磺化工的基础原料；加入火药可制高爆炸药"),

    SULFUR_BLOCK(Material.YELLOW_CONCRETE, "硫磺方块", true, null,
            "硫磺洞穴的主体矿块，挖掘掉落硫磺粉；燃烧时排放 SO2"),

    STRONG_SULFUR_BLOCK(Material.ORANGE_CONCRETE, "强力硫磺块", true, null,
            "持续冒出 H2S；上方有水即形成硫磺池（毒水）"),

    CINNABAR_ORE(Material.REDSTONE_ORE, "丹砂矿石", true, null,
            "HgS 矿石；直接挖掘会碎裂，需用铁桶收集"),

    CINNABAR_BUCKET(Material.BUCKET, "丹砂桶", false, null,
            "一桶丹砂（HgS），放入熔炉炼汞"),

    SULFUROUS_ACID_BOTTLE(Material.POTION, "亚硫酸", false, Color.fromRGB(0xC9D6A3),
            "H2SO3 稀溶液；置于炼药锅中可氧化为硫酸"),

    SULFURIC_ACID_BOTTLE(Material.SPLASH_POTION, "浓硫酸", false, Color.fromRGB(0xB8B84A),
            "可泼溅腐蚀；不可滞留、不可萤石强化"),

    SULFURIC_ACID_BUCKET(Material.BUCKET, "浓硫酸桶", false, null,
            "铁桶盛装（铁已被钝化膜保护）；右键倾倒形成酸池"),

    SULFUROUS_ACID_BUCKET(Material.BUCKET, "亚硫酸桶", false, null,
            "环保漏斗的产物；倒回酿造台继续氧化"),

    H2S_BOTTLE(Material.SPLASH_POTION, "硫化氢水溶液", false, Color.fromRGB(0xD8D8D8),
            "剧毒且易挥发；用玻璃瓶收集于硫磺池"),

    MERCURY_BOTTLE(Material.GLASS_BOTTLE, "汞", false, Color.fromRGB(0xC0C0C0),
            "金属汞；用于制作金汞齐/铜汞齐或洗去镀层"),

    GOLD_AMALGAM_BOTTLE(Material.GLASS_BOTTLE, "金汞齐", false, Color.fromRGB(0xE6C34A),
            "在铁砧上与装备合成即可镀金"),

    COPPER_AMALGAM_BOTTLE(Material.GLASS_BOTTLE, "铜汞齐", false, Color.fromRGB(0xC87D4A),
            "倒入炼药锅后投入方块可为方块镀铜防腐"),

    HIGH_EXPLOSIVE(Material.GUNPOWDER, "高爆炸药", false, null,
            "硫磺强化火药；按 TNT 配方合成高爆 TNT"),

    HIGH_EXPLOSIVE_TNT(Material.TNT, "高爆 TNT", true, null,
            "威力翻倍，爆炸附带 SO2 酸雾"),

    ACID_FOG_BOMB(Material.TNT, "酸雾弹", true, null,
            "按 TNT 配方以硫磺合成；爆炸不破坏地形，产生酸雾圈");

    private final Material base;
    private final String display;
    private final boolean block;
    private final Color color;
    private final String lore;

    CustomItem(Material base, String display, boolean block, Color color, String lore) {
        this.base = base;
        this.display = display;
        this.block = block;
        this.color = color;
        this.lore = lore;
    }

    public Material base() { return base; }
    public String display() { return display; }
    /** true = 放置后需要 CustomBlockStore 跟踪的「自定义方块」 */
    public boolean isBlock() { return block; }
    /** 药水类液体的颜色（非药水为 null） */
    public Color color() { return color; }
    public String lore() { return lore; }
    /** 资源包 CustomModelData 预留位：1000 + ordinal */
    public int modelData() { return 1000 + ordinal(); }
}
