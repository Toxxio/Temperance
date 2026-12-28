package me.temperance;

import java.util.Arrays;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

final class TemperanceItem {
    private static NamespacedKey key;

    private TemperanceItem() {
    }

    static void init(Plugin plugin) {
        key = new NamespacedKey(plugin, "weapon");
    }

    static boolean is(ItemStack item) {
        return item != null && item.getType() == Material.NETHERITE_SWORD && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    static ItemStack create(Plugin plugin) {
        ItemStack item = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = item.getItemMeta();
        meta.setItemModel(new NamespacedKey("temperance", "temperance"));
        meta.displayName(Fx.mm("<!italic><gradient:#fff3b0:#e0a43a:#8ff0ff><bold>⚖ TEMPERANCE ⚖</bold></gradient>"));

        int sentence = plugin.getConfig().getInt("judgement.sentence-seconds", 30);
        String[] lore = {
                "<dark_gray><st>                                    </st>",
                "<gray><italic>\"No one stands above the scale.\"",
                "",
                "<gold>✦ <bold>EQUILIBRIUM</bold> <dark_gray>• passive",
                "<gray>Whoever is armed beyond you",
                "<gray>is weighed down <white>to your measure</white>.",
                "",
                "<red>✦ <bold>THE GREAT JUDGEMENT</bold> <dark_gray>• sneak + left-click",
                "<gray>Set a soul against the feather.",
                "<gray>Whoever raised a hand to you is",
                "<dark_red><bold>GUILTY</bold></dark_red><gray>: every curse, <red>" + sentence + " seconds</red>.",
                "",
                "<dark_gray><italic>Excess is a debt. The Balance collects.",
                "<dark_gray><st>                                    </st>",
                "<gradient:#fff3b0:#e0a43a><bold>HEAVENLY VIRTUE • DIVINE RELIC</bold></gradient>"
        };
        meta.lore(Arrays.stream(lore).map(line -> Fx.mm("<!italic>" + line)).toList());

        double damage = plugin.getConfig().getDouble("weapon.damage", 9);
        double speed = plugin.getConfig().getDouble("weapon.attack-speed", 1.6);
        meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(new NamespacedKey(plugin, "damage"),
                damage - 1, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(new NamespacedKey(plugin, "speed"),
                speed - 4, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        meta.setUnbreakable(true);
        meta.setEnchantmentGlintOverride(false);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }
}
