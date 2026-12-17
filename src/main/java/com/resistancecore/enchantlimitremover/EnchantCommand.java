package com.resistancecore.enchantlimitremover;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

public class EnchantCommand implements TabExecutor {

    private static final List<String> SUBCOMMANDS = List.of("add", "remove", "clear", "list", "info", "reload");
    private static final int[] COMMON_LEVELS = {1, 2, 3, 4, 5, 10, 15, 20, 25, 30, 50, 100};

    private final EnchantLimitRemover plugin;
    private final EnchantCost cost;
    private final Map<UUID, Long> cooldowns = new HashMap<>();

    public EnchantCommand(EnchantLimitRemover plugin) {
        this.plugin = plugin;
        this.cost = new EnchantCost(plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(plugin.getMessage("player-only"));
            return true;
        }

        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (!SUBCOMMANDS.contains(sub)) {
            sendHelp(player);
            return true;
        }
        if (!canUse(player, sub)) {
            player.sendMessage(plugin.getMessage("no-permission"));
            return true;
        }

        switch (sub) {
            case "add" -> {
                if (args.length < 3) {
                    player.sendMessage(plugin.getMessage("usage-add"));
                } else {
                    add(player, args[1], args[2]);
                }
            }
            case "remove" -> {
                if (args.length < 2) {
                    player.sendMessage(plugin.getMessage("usage-remove"));
                } else {
                    remove(player, args[1]);
                }
            }
            case "clear" -> clear(player);
            case "list" -> list(player);
            case "info" -> info(player);
            case "reload" -> {
                plugin.reloadConfig();
                cooldowns.clear();
                player.sendMessage(plugin.getMessage("config-reloaded"));
            }
        }
        return true;
    }

    private boolean canUse(Player player, String sub) {
        return player.hasPermission("elr.admin") || player.hasPermission("elr.command." + sub);
    }

    private void sendHelp(Player player) {
        player.sendMessage(plugin.getMessage("help-header"));
        for (String sub : SUBCOMMANDS) {
            if (canUse(player, sub)) {
                player.sendMessage(plugin.getMessage("help-" + sub));
            }
        }
    }

    private void add(Player player, String name, String levelArg) {
        if (isOnCooldown(player)) {
            return;
        }
        ItemStack item = getHeldItem(player);
        if (item == null) {
            return;
        }
        Enchantment enchantment = findEnchantment(player, name);
        if (enchantment == null) {
            return;
        }

        int level;
        try {
            level = Integer.parseInt(levelArg);
        } catch (NumberFormatException e) {
            level = 0;
        }
        if (level < 1) {
            player.sendMessage(plugin.getMessage("invalid-level"));
            return;
        }

        String key = enchantment.getKey().getKey();
        if (plugin.isDisabled(enchantment) && !player.hasPermission("elr.bypass.disabled")) {
            player.sendMessage(plugin.getMessage("enchant-disabled").replace("{enchantment}", key));
            return;
        }

        int max = plugin.getMaxLevel(player, enchantment, item.getType());
        if (level > max) {
            player.sendMessage(plugin.getMessage("level-too-high").replace("{max-level}", String.valueOf(max)));
            return;
        }

        // Enchant before charging, so a held stack of the payment item isn't taken as payment
        int oldLevel = ItemEnchants.get(item).getOrDefault(enchantment, 0);
        ItemEnchants.set(item, enchantment, level);
        if (!cost.charge(player, level)) {
            ItemEnchants.set(item, enchantment, oldLevel);
            return;
        }
        startCooldown(player);

        plugin.debug(player.getName() + " added " + key + " " + level + " to " + item.getType());
        if (plugin.getConfig().getBoolean("show-messages")) {
            player.sendMessage(plugin.getMessage("enchant-added")
                    .replace("{enchantment}", key)
                    .replace("{level}", String.valueOf(level)));
        }
    }

    private void remove(Player player, String name) {
        ItemStack item = getHeldItem(player);
        if (item == null) {
            return;
        }
        Enchantment enchantment = findEnchantment(player, name);
        if (enchantment == null) {
            return;
        }

        String key = enchantment.getKey().getKey();
        if (!ItemEnchants.get(item).containsKey(enchantment)) {
            player.sendMessage(plugin.getMessage("not-on-item").replace("{enchantment}", key));
            return;
        }
        ItemEnchants.set(item, enchantment, 0);
        player.sendMessage(plugin.getMessage("enchant-removed").replace("{enchantment}", key));
    }

    private void clear(Player player) {
        ItemStack item = getHeldItem(player);
        if (item == null) {
            return;
        }
        for (Enchantment enchantment : ItemEnchants.get(item).keySet()) {
            ItemEnchants.set(item, enchantment, 0);
        }
        player.sendMessage(plugin.getMessage("enchants-cleared"));
    }

    private void list(Player player) {
        player.sendMessage(plugin.getMessage("list-header")
                .replace("{max-level}", String.valueOf(plugin.getMaxLevel(player, null, null))));
        for (Enchantment enchantment : EnchantLimitRemover.getEnchantmentRegistry()) {
            player.sendMessage(plugin.getMessage(plugin.isDisabled(enchantment) ? "list-disabled" : "list-entry")
                    .replace("{enchantment}", enchantment.getKey().getKey())
                    .replace("{vanilla-max}", String.valueOf(enchantment.getMaxLevel())));
        }
    }

    private void info(Player player) {
        ItemStack item = getHeldItem(player);
        if (item == null) {
            return;
        }

        player.sendMessage(plugin.getMessage("info-item").replace("{item}", item.getType().name()));
        Map<Enchantment, Integer> enchants = ItemEnchants.get(item);
        if (enchants.isEmpty()) {
            player.sendMessage(plugin.getMessage("info-none"));
        }
        enchants.forEach((enchantment, level) -> player.sendMessage(plugin.getMessage("info-entry")
                .replace("{enchantment}", enchantment.getKey().getKey())
                .replace("{level}", String.valueOf(level))
                .replace("{max-level}", String.valueOf(plugin.getMaxLevel(player, enchantment, item.getType())))));
        player.sendMessage(plugin.getMessage("info-max-level")
                .replace("{max-level}", String.valueOf(plugin.getMaxLevel(player, null, null))));
    }

    private ItemStack getHeldItem(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.getType().isAir()) {
            player.sendMessage(plugin.getMessage("no-item"));
            return null;
        }
        return item;
    }

    private Enchantment findEnchantment(Player player, String name) {
        Enchantment enchantment = EnchantLimitRemover.getEnchantment(name);
        if (enchantment == null) {
            player.sendMessage(plugin.getMessage("invalid-enchant"));
        }
        return enchantment;
    }

    private boolean isOnCooldown(Player player) {
        long left = cooldowns.getOrDefault(player.getUniqueId(), 0L) - System.currentTimeMillis();
        if (left <= 0 || !hasCooldown(player)) {
            return false;
        }
        player.sendMessage(plugin.getMessage("cooldown-active")
                .replace("{time}", String.valueOf((left + 999) / 1000)));
        return true;
    }

    private void startCooldown(Player player) {
        if (hasCooldown(player)) {
            long duration = plugin.getConfig().getLong("cooldowns.duration") * 1000;
            cooldowns.put(player.getUniqueId(), System.currentTimeMillis() + duration);
        }
    }

    private boolean hasCooldown(Player player) {
        return plugin.getConfig().getBoolean("cooldowns.enabled") && !player.hasPermission("elr.bypass.cooldown");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!(sender instanceof Player player)) {
            return List.of();
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        List<String> options = List.of();
        if (args.length == 1) {
            options = SUBCOMMANDS.stream().filter(option -> canUse(player, option)).toList();
        } else if (!canUse(player, sub)) {
            return List.of();
        } else if (args.length == 2 && (sub.equals("add") || sub.equals("remove"))) {
            options = suggestEnchantments(sub.equals("add") && !player.hasPermission("elr.bypass.disabled"));
        } else if (args.length == 3 && sub.equals("add")) {
            options = suggestLevels(player, args[1]);
        }

        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.startsWith(typed)).toList();
    }

    private List<String> suggestEnchantments(boolean hideDisabled) {
        List<String> names = new ArrayList<>();
        for (Enchantment enchantment : EnchantLimitRemover.getEnchantmentRegistry()) {
            if (!hideDisabled || !plugin.isDisabled(enchantment)) {
                names.add(enchantment.getKey().getKey());
            }
        }
        names.sort(null);
        return names;
    }

    private List<String> suggestLevels(Player player, String name) {
        Enchantment enchantment = EnchantLimitRemover.getEnchantment(name);
        int max = plugin.getMaxLevel(player, enchantment, player.getInventory().getItemInMainHand().getType());

        TreeSet<Integer> levels = new TreeSet<>();
        for (int level : COMMON_LEVELS) {
            levels.add(level);
        }
        levels.add(max);
        return levels.headSet(max, true).stream().map(String::valueOf).toList();
    }
}
