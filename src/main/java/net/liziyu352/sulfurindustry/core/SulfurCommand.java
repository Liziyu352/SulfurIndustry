package net.liziyu352.sulfurindustry.core;

import net.liziyu352.sulfurindustry.SulfurIndustry;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Chunk;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /sulfur 主命令：give / pollution / reload。 */
public class SulfurCommand implements CommandExecutor, TabCompleter {

    private final SulfurIndustry plugin;

    public SulfurCommand(SulfurIndustry plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(Component.text("用法: /sulfur give|pollution|reload", NamedTextColor.RED));
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "give" -> handleGive(sender, args);
            case "pollution" -> handlePollution(sender, args);
            case "reload" -> handleReload(sender);
            default -> sender.sendMessage(Component.text("未知子命令: " + args[0], NamedTextColor.RED));
        }
        return true;
    }

    private void handleGive(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("give 只能由玩家执行", NamedTextColor.RED));
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(Component.text("用法: /sulfur give <物品> [数量]", NamedTextColor.RED));
            return;
        }
        CustomItem item;
        try {
            item = CustomItem.valueOf(args[1].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            sender.sendMessage(Component.text("未知物品: " + args[1], NamedTextColor.RED));
            return;
        }
        int amount = 1;
        if (args.length >= 3) {
            try {
                amount = Math.max(1, Math.min(64, Integer.parseInt(args[2])));
            } catch (NumberFormatException e) {
                sender.sendMessage(Component.text("数量必须是数字: " + args[2], NamedTextColor.RED));
                return;
            }
        }
        player.getInventory().addItem(plugin.items().create(item, amount));
        player.sendMessage(Component.text("已给予 " + item.display() + " x" + amount, NamedTextColor.GREEN));
    }

    private void handlePollution(CommandSender sender, String[] args) {
        if (args.length >= 2 && args[1].equalsIgnoreCase("set")) {
            if (!sender.hasPermission("sulfurindustry.admin")) {
                sender.sendMessage(Component.text("需要 sulfurindustry.admin 权限", NamedTextColor.RED));
                return;
            }
            if (!(sender instanceof Player player) || args.length < 3) {
                sender.sendMessage(Component.text("用法: /sulfur pollution set <数值>（以脚下区块为准）", NamedTextColor.RED));
                return;
            }
            int value;
            try {
                value = Integer.parseInt(args[2]);
            } catch (NumberFormatException e) {
                sender.sendMessage(Component.text("数值必须是整数", NamedTextColor.RED));
                return;
            }
            plugin.pollution().set(PollutionTracker.keyOf(player.getLocation().getChunk()), value);
            sender.sendMessage(Component.text("已设置当前区块污染值为 " + value, NamedTextColor.GREEN));
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("clear")) {
            if (!sender.hasPermission("sulfurindustry.admin")) {
                sender.sendMessage(Component.text("需要 sulfurindustry.admin 权限", NamedTextColor.RED));
                return;
            }
            if (sender instanceof Player player) {
                Chunk chunk = player.getLocation().getChunk();
                plugin.pollution().clear(chunk);
                sender.sendMessage(Component.text("已清除当前区块 (" + chunk.getX() + "," + chunk.getZ() + ") 的污染", NamedTextColor.GREEN));
            } else {
                plugin.pollution().clearAll();
                sender.sendMessage(Component.text("已清除全部污染数据", NamedTextColor.GREEN));
            }
            return;
        }
        if (sender instanceof Player player) {
            Chunk chunk = player.getLocation().getChunk();
            int pollution = plugin.pollution().get(chunk);
            sender.sendMessage(Component.text(
                    "当前区块 (" + chunk.getX() + "," + chunk.getZ() + ") 污染值: " + pollution
                            + " / 酸雨阈值 " + plugin.config().rainThreshold(),
                    pollution >= plugin.config().rainThreshold() ? NamedTextColor.RED : NamedTextColor.YELLOW));
        } else {
            sender.sendMessage(Component.text("污染 get 需要玩家执行；控制台可用 /sulfur pollution clear", NamedTextColor.YELLOW));
        }
    }

    private void handleReload(CommandSender sender) {
        if (!sender.hasPermission("sulfurindustry.admin")) {
            sender.sendMessage(Component.text("需要 sulfurindustry.admin 权限", NamedTextColor.RED));
            return;
        }
        plugin.config().reload();
        sender.sendMessage(Component.text("SulfurIndustry 配置已重载", NamedTextColor.GREEN));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Arrays.asList("give", "pollution", "reload");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            return Arrays.stream(CustomItem.values()).map(CustomItem::name).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("pollution")) {
            return Arrays.asList("get", "set", "clear");
        }
        return List.of();
    }
}
