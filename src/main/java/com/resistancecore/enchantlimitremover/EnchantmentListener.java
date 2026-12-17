package com.resistancecore.enchantlimitremover;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class EnchantmentListener implements Listener {

    private final EnchantLimitRemover plugin;

    public EnchantmentListener(EnchantLimitRemover plugin) {
        this.plugin = plugin;
    }

    // Only touch the enchantment map here and let the server do the rest.
    // getExpLevelCost() is the level needed for the button (up to 30), not what it costs.
    @EventHandler(ignoreCancelled = true)
    public void onEnchantItem(EnchantItemEvent event) {
        Player player = event.getEnchanter();
        if (!player.hasPermission("elr.use")) {
            return;
        }

        Material type = event.getItem().getType();
        if (type == Material.BOOK) {
            if (!plugin.getConfig().getBoolean("enchanting-table.fix-book-enchanting")) {
                return;
            }
            type = Material.ENCHANTED_BOOK;
        }

        Map<Enchantment, Integer> enchants = event.getEnchantsToAdd();
        boolean changed = false;

        for (Map.Entry<Enchantment, Integer> entry : new HashMap<>(enchants).entrySet()) {
            Enchantment enchantment = entry.getKey();
            String name = enchantment.getKey().getKey();

            if (plugin.isDisabled(enchantment) && !player.hasPermission("elr.bypass.disabled")) {
                enchants.remove(enchantment);
                changed = true;
                send(player, plugin.getMessage("enchant-disabled").replace("{enchantment}", name));
                continue;
            }

            int max = plugin.getMaxLevel(player, enchantment, type);
            if (entry.getValue() > max) {
                if (max > 0) {
                    enchants.put(enchantment, max);
                } else {
                    enchants.remove(enchantment);
                }
                changed = true;
                send(player, plugin.getMessage("max-level-limited")
                        .replace("{level}", String.valueOf(max))
                        .replace("{enchantment}", name));
            }
        }

        // an empty map means the server won't enchant or charge anything
        if (enchants.isEmpty()) {
            return;
        }
        if (!plugin.getConfig().getBoolean("enchanting-table.consume-resources")) {
            refund(player, event.whichButton() + 1);
        }
        if (changed) {
            send(player, plugin.getMessage("item-enchanted"));
            logActivity(player, "enchanted " + type);
        }
    }

    private void refund(Player player, int cost) {
        int levelBefore = player.getLevel();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            // level didn't drop, so another plugin cancelled it
            if (!player.isOnline() || player.getLevel() != levelBefore - cost) {
                return;
            }
            player.giveExpLevels(cost);
            if (player.getGameMode() == GameMode.CREATIVE) {
                return; // creative doesn't use up lapis
            }
            player.getInventory().addItem(new ItemStack(Material.LAPIS_LAZULI, cost)).values()
                    .forEach(left -> player.getWorld().dropItem(player.getLocation(), left));
        });
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        ItemStack original = event.getResult();
        if (original == null || original.getType().isAir()) {
            return;
        }
        if (!(event.getView().getPlayer() instanceof Player player) || !player.hasPermission("elr.use")) {
            return;
        }

        ItemStack result = original.clone();
        boolean raised = raiseCombinedLevels(player, event.getInventory(), result);
        boolean limited = applyLimits(player, result);
        if (raised || limited) {
            event.setResult(result);
        }
        if (limited) {
            logActivity(player, "had an anvil result limited");
        }
    }

    // Vanilla drops combined enchantments back to their normal max, so X + X would give V
    private boolean raiseCombinedLevels(Player player, Inventory anvil, ItemStack result) {
        ItemStack left = anvil.getItem(0);
        ItemStack right = anvil.getItem(1);
        if (left == null || right == null) {
            return false;
        }

        Map<Enchantment, Integer> leftEnchants = ItemEnchants.get(left);
        Map<Enchantment, Integer> rightEnchants = ItemEnchants.get(right);
        boolean changed = false;

        for (Map.Entry<Enchantment, Integer> entry : ItemEnchants.get(result).entrySet()) {
            Enchantment enchantment = entry.getKey();
            int a = leftEnchants.getOrDefault(enchantment, 0);
            int b = rightEnchants.getOrDefault(enchantment, 0);

            int level = Math.max(a, b);
            // two Mending books shouldn't make Mending II
            if (a == b && enchantment.getMaxLevel() > 1) {
                level++;
            }
            level = Math.min(level, plugin.getMaxLevel(player, enchantment, result.getType()));

            if (level > entry.getValue()) {
                ItemEnchants.set(result, enchantment, level);
                changed = true;
            }
        }
        return changed;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (checkInventory(player)) {
                send(player, plugin.getMessage("inventory-fixed"));
            }
        }, 20L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        checkNextTick(event.getWhoClicked());
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        checkNextTick(event.getWhoClicked());
    }

    // whatever is on the cursor goes back into the inventory
    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        checkNextTick(event.getPlayer());
    }

    // The item hasn't moved yet during the event. Only the player's own inventory is
    // checked, so looking through a chest doesn't change what's inside.
    private void checkNextTick(HumanEntity human) {
        if (human instanceof Player player && plugin.isEnabled()) {
            plugin.getServer().getScheduler().runTask(plugin, () -> checkInventory(player));
        }
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player) || !player.hasPermission("elr.use")) {
            return;
        }

        ItemStack item = event.getItem().getItemStack();
        if (applyLimits(player, item)) {
            event.getItem().setItemStack(item);
        }
    }

    private boolean checkInventory(Player player) {
        if (!player.isOnline() || !player.hasPermission("elr.use")) {
            return false;
        }
        boolean changed = false;
        for (ItemStack item : player.getInventory().getContents()) {
            changed |= applyLimits(player, item);
        }
        return changed;
    }

    /** Lowers or removes everything the player isn't allowed to have. Returns true if the item changed. */
    private boolean applyLimits(Player player, ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return false;
        }

        String itemName = item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        boolean changed = false;

        for (Map.Entry<Enchantment, Integer> entry : ItemEnchants.get(item).entrySet()) {
            Enchantment enchantment = entry.getKey();
            String name = enchantment.getKey().getKey();
            int level = entry.getValue();

            if (plugin.isDisabled(enchantment) && !player.hasPermission("elr.bypass.disabled")) {
                ItemEnchants.set(item, enchantment, 0);
                changed = true;
                send(player, plugin.getMessage("enchant-disabled-removed")
                        .replace("{enchantment}", name)
                        .replace("{item}", itemName));
                continue;
            }

            if (plugin.isBelowBaseLimit(level)) {
                continue;
            }
            int max = plugin.getMaxLevel(player, enchantment, item.getType());
            if (level > max) {
                ItemEnchants.set(item, enchantment, max);
                changed = true;
                plugin.debug(player.getName() + ": " + name + " " + level + " -> " + max + " on " + itemName);
                send(player, plugin.getMessage("enchant-level-reduced")
                        .replace("{enchantment}", name)
                        .replace("{old-level}", String.valueOf(level))
                        .replace("{new-level}", String.valueOf(max))
                        .replace("{item}", itemName));
            }
        }
        return changed;
    }

    private void send(Player player, String message) {
        if (plugin.getConfig().getBoolean("show-messages")) {
            player.sendMessage(message);
        }
    }

    private void logActivity(Player player, String action) {
        if (plugin.getConfig().getBoolean("security.log-activities")) {
            plugin.getLogger().info(player.getName() + " " + action);
        }
    }
}
