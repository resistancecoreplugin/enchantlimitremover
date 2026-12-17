package com.resistancecore.enchantlimitremover;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class EnchantLimitRemover extends JavaPlugin {

    // Minecraft can't store anything higher than this on an item
    static final int MAX_LEVEL = 255;

    private FileConfiguration indonesian;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadConfig();
        indonesian = YamlConfiguration.loadConfiguration(
                new InputStreamReader(getResource("messages_id.yml"), StandardCharsets.UTF_8));

        getServer().getPluginManager().registerEvents(new EnchantmentListener(this), this);

        // also handles tab completion
        getCommand("elrenchant").setExecutor(new EnchantCommand(this));

        getLogger().info("Max enchant level: " + getConfig().getInt("max-enchant-level")
                + " (hard limit " + getConfig().getInt("security.absolute-max-level") + ")");

        if (getConfig().getBoolean("check-for-updates")) {
            UpdateChecker.run(this);
        }
    }

    @Override
    public void reloadConfig() {
        super.reloadConfig();
        validateConfig();
    }

    private void validateConfig() {
        FileConfiguration config = getConfig();
        boolean changed = false;

        int absoluteMax = config.getInt("security.absolute-max-level");
        if (absoluteMax < 1 || absoluteMax > MAX_LEVEL) {
            getLogger().warning("absolute-max-level must be between 1 and " + MAX_LEVEL
                    + " (was " + absoluteMax + "), using " + MAX_LEVEL);
            absoluteMax = MAX_LEVEL;
            config.set("security.absolute-max-level", absoluteMax);
            changed = true;
        }

        int baseMax = config.getInt("max-enchant-level");
        if (baseMax < 1 || baseMax > absoluteMax) {
            int fixed = baseMax < 1 ? Math.min(10, absoluteMax) : absoluteMax;
            getLogger().warning("max-enchant-level must be between 1 and " + absoluteMax
                    + " (was " + baseMax + "), using " + fixed);
            config.set("max-enchant-level", fixed);
            changed = true;
        }

        String language = config.getString("language", "en");
        if (!language.equals("en") && !language.equals("id")) {
            getLogger().warning("Unknown language '" + language + "', using en");
            config.set("language", "en");
            changed = true;
        }

        if (config.getBoolean("cooldowns.enabled") && config.getInt("cooldowns.duration") < 0) {
            getLogger().warning("cooldowns.duration can't be negative, using 60");
            config.set("cooldowns.duration", 60);
            changed = true;
        }

        if (config.getBoolean("economy.enabled") && config.getDouble("economy.cost-per-level") < 0) {
            getLogger().warning("economy.cost-per-level can't be negative, using 100");
            config.set("economy.cost-per-level", 100.0);
            changed = true;
        }

        List<String> disabled = config.getStringList("disabled-enchantments");
        List<String> known = new ArrayList<>();
        for (String name : disabled) {
            Enchantment enchantment = getEnchantment(name);
            if (enchantment == null) {
                getLogger().warning("Unknown enchantment in disabled-enchantments: " + name);
            } else {
                known.add(enchantment.getKey().getKey());
            }
        }
        if (!known.equals(disabled)) {
            config.set("disabled-enchantments", known);
            changed = true;
        }

        ConfigurationSection items = config.getConfigurationSection("item-specific-limits.items");
        if (config.getBoolean("item-specific-limits.enabled") && items != null) {
            for (String item : items.getKeys(false)) {
                if (Material.matchMaterial(item) == null) {
                    getLogger().warning("Unknown item in item-specific-limits: " + item);
                    items.set(item, null);
                    changed = true;
                }
            }
        }

        if (changed) {
            saveConfig();
        }
    }

    static Registry<Enchantment> getEnchantmentRegistry() {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
    }

    /** Accepts both "sharpness" and "minecraft:sharpness", returns null if it doesn't exist. */
    static Enchantment getEnchantment(String name) {
        NamespacedKey key = NamespacedKey.fromString(name.toLowerCase(Locale.ROOT));
        return key == null ? null : getEnchantmentRegistry().get(key);
    }

    /**
     * Highest level this player may have. Enchantment and item can be null to
     * ignore item-specific limits.
     */
    int getMaxLevel(Player player, Enchantment enchantment, Material item) {
        FileConfiguration config = getConfig();
        int absoluteMax = config.getInt("security.absolute-max-level");
        if (player.hasPermission("elr.bypass.limits")) {
            return absoluteMax;
        }

        int max = Math.max(config.getInt("max-enchant-level"), getPermissionLevel(player));

        if (enchantment != null && item != null && config.getBoolean("item-specific-limits.enabled")) {
            String path = "item-specific-limits.items." + item.name() + "." + enchantment.getKey().getKey();
            // ignore the defaults in the jar, otherwise entries the owner deleted would still count
            if (config.contains(path, true)) {
                max = config.getInt(path);
            }
        }
        return Math.min(max, absoluteMax);
    }

    /** True if this level is fine for everyone, so there is no need to look up permissions. */
    boolean isBelowBaseLimit(int level) {
        return level <= getConfig().getInt("max-enchant-level")
                && !getConfig().getBoolean("item-specific-limits.enabled");
    }

    /** Highest elr.level.<number> the player has, 0 if none. */
    private int getPermissionLevel(Player player) {
        if (!getConfig().getBoolean("use-permission-levels")) {
            return 0;
        }
        if (player.hasPermission("elr.level.1000") || player.hasPermission("elr.level.500")) {
            return MAX_LEVEL;
        }
        for (int level = MAX_LEVEL; level > 0; level--) {
            if (player.hasPermission("elr.level." + level)) {
                return level;
            }
        }
        return 0;
    }

    boolean isDisabled(Enchantment enchantment) {
        return getConfig().getStringList("disabled-enchantments").contains(enchantment.getKey().getKey());
    }

    String getMessage(String key) {
        FileConfiguration config = getConfig();
        String path = "messages." + key;
        String message = config.getString(path);
        boolean edited = !message.equals(config.getDefaults().getString(path));
        if (!edited && "id".equals(config.getString("language"))) {
            message = indonesian.getString(key, message);
        }
        return message.replace("{prefix}", config.getString("messages.prefix"));
    }

    void debug(String message) {
        if (getConfig().getBoolean("debug")) {
            getLogger().info("[DEBUG] " + message);
        }
    }
}
