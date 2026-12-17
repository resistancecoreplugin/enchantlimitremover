package com.resistancecore.enchantlimitremover;

import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads and writes enchantments the same way for books and normal items.
 * Enchanted books keep theirs as "stored" enchantments in the item meta.
 */
final class ItemEnchants {

    private ItemEnchants() {
    }

    static Map<Enchantment, Integer> get(ItemStack item) {
        if (item.getItemMeta() instanceof EnchantmentStorageMeta meta) {
            return new LinkedHashMap<>(meta.getStoredEnchants());
        }
        return new LinkedHashMap<>(item.getEnchantments());
    }

    /** Level 0 removes the enchantment. */
    static void set(ItemStack item, Enchantment enchantment, int level) {
        if (item.getItemMeta() instanceof EnchantmentStorageMeta meta) {
            if (level > 0) {
                meta.addStoredEnchant(enchantment, level, true);
            } else {
                meta.removeStoredEnchant(enchantment);
            }
            item.setItemMeta(meta);
        } else if (level > 0) {
            item.addUnsafeEnchantment(enchantment, level);
        } else {
            item.removeEnchantment(enchantment);
        }
    }
}
