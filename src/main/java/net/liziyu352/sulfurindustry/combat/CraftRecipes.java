package net.liziyu352.sulfurindustry.combat;

import net.liziyu352.sulfurindustry.SulfurIndustry;
import net.liziyu352.sulfurindustry.core.CustomItem;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;

/**
 * 手搓合成判定（高爆炸药 / 高爆 TNT / 酸雾弹）。
 *
 * <p>hack：不用 Bukkit Recipe API 注册配方。自定义物品只能靠 PDC 区分身份，而原版配方引擎
 * 只按 Material 匹配，会把普通火药/黄染料误判成自定义材料；这里在 PrepareItemCraftEvent
 * 里直接读 3x3 矩阵手动判定并覆盖结果。代价是合成书里不显示这些配方，也不支持 shift
 * 批量合成（一次只合一批，简化决策）。</p>
 */
public class CraftRecipes implements Listener {

    private final SulfurIndustry plugin;

    public CraftRecipes(SulfurIndustry plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPrepare(PrepareItemCraftEvent event) {
        if (event.isRepair()) {
            return;
        }
        CraftingInventory inv = event.getInventory();
        ItemStack[] matrix = inv.getMatrix();
        // 玩家 2x2 合成格只有 4 格，必须 3x3 工作台才可能凑齐 9 格配方
        if (matrix.length < 9) {
            return;
        }
        // 9 格必须全是单个物品：堆叠格原版只扣 1 个，直接放行会变成歧义配方
        for (int i = 0; i < 9; i++) {
            ItemStack stack = matrix[i];
            if (stack == null || stack.getType().isAir() || stack.getAmount() != 1) {
                return;
            }
        }
        if (isHighExplosiveShapeless(matrix)) {
            inv.setResult(plugin.items().create(CustomItem.HIGH_EXPLOSIVE, 4));
            return;
        }
        if (!isSandCorners(matrix)) {
            return;
        }
        // 十字是普通火药的 TNT 配方仍由原版处理（结果保持原版 TNT），这里只认自定义材料
        if (isCross(matrix, CustomItem.HIGH_EXPLOSIVE)) {
            inv.setResult(plugin.items().create(CustomItem.HIGH_EXPLOSIVE_TNT, 1));
        } else if (isCross(matrix, CustomItem.SULFUR_POWDER)) {
            inv.setResult(plugin.items().create(CustomItem.ACID_FOG_BOMB, 1));
        }
    }

    /** 形状无关：恰好 4 个普通火药 + 5 个自定义硫磺粉。 */
    private boolean isHighExplosiveShapeless(ItemStack[] matrix) {
        int gunpowder = 0;
        int sulfur = 0;
        for (ItemStack stack : matrix) {
            if (stack.getType() == Material.GUNPOWDER && !plugin.items().isCustom(stack)) {
                gunpowder++;
            } else if (plugin.items().getCustomItem(stack) == CustomItem.SULFUR_POWDER) {
                sulfur++;
            }
        }
        return gunpowder == 4 && sulfur == 5;
    }

    private boolean isSandCorners(ItemStack[] matrix) {
        for (int corner : new int[]{0, 2, 6, 8}) {
            if (matrix[corner].getType() != Material.SAND) {
                return false;
            }
        }
        return true;
    }

    private boolean isCross(ItemStack[] matrix, CustomItem item) {
        for (int slot : new int[]{1, 3, 4, 5, 7}) {
            if (plugin.items().getCustomItem(matrix[slot]) != item) {
                return false;
            }
        }
        return true;
    }
}
