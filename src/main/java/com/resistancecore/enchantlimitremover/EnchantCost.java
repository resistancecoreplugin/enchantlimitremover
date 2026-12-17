package com.resistancecore.enchantlimitremover;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.Locale;

/** Charges players for /elrenchant add, with Vault money or with items. */
final class EnchantCost {

    private final EnchantLimitRemover plugin;

    EnchantCost(EnchantLimitRemover plugin) {
        this.plugin = plugin;
    }

    /** Returns false if the player can't pay. They have been told why in that case. */
    boolean charge(Player player, int level) {
        FileConfiguration config = plugin.getConfig();
        if (!config.getBoolean("economy.enabled") || player.hasPermission("elr.bypass.cost")) {
            return true;
        }
        if (config.getBoolean("economy.use-item-economy")) {
            return chargeItems(player, level);
        }
        if (!plugin.getServer().getPluginManager().isPluginEnabled("Vault")) {
            player.sendMessage(plugin.getMessage("economy-unavailable"));
            return false;
        }
        return VaultMoney.charge(plugin, player, level * config.getDouble("economy.cost-per-level"));
    }

    private boolean chargeItems(Player player, int level) {
        Material material = Material.matchMaterial(plugin.getConfig().getString("economy.item.material", ""));
        if (material == null || !material.isItem()) {
            player.sendMessage(plugin.getMessage("economy-unavailable"));
            return false;
        }

        int amount = (int) Math.ceil(level * plugin.getConfig().getDouble("economy.item.value"));
        if (amount < 1) {
            return true;
        }
        if (!player.getInventory().containsAtLeast(new ItemStack(material), amount)) {
            String cost = amount + " " + material.name().toLowerCase(Locale.ROOT).replace('_', ' ');
            player.sendMessage(plugin.getMessage("cannot-afford").replace("{cost}", cost));
            return false;
        }
        player.getInventory().removeItem(new ItemStack(material, amount));
        return true;
    }

    // Own class, so the plugin still loads on servers without Vault
    private static final class VaultMoney {

        static boolean charge(EnchantLimitRemover plugin, Player player, double cost) {
            RegisteredServiceProvider<Economy> provider =
                    plugin.getServer().getServicesManager().getRegistration(Economy.class);
            if (provider == null) {
                player.sendMessage(plugin.getMessage("economy-unavailable"));
                return false;
            }

            Economy economy = provider.getProvider();
            if (!economy.has(player, cost) || !economy.withdrawPlayer(player, cost).transactionSuccess()) {
                player.sendMessage(plugin.getMessage("cannot-afford").replace("{cost}", economy.format(cost)));
                return false;
            }
            return true;
        }
    }
}
