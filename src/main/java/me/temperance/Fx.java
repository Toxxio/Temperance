package me.temperance;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Small helpers shared by every effect. */
final class Fx {
    static final String TAG = "temperance_fx";

    private Fx() {
    }

    static Component mm(String text) {
        return MiniMessage.miniMessage().deserialize(text);
    }

    /** An item that only exists to show one of the resource pack models. */
    static ItemStack model(String name) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.setItemModel(new NamespacedKey("temperance", name));
        stack.setItemMeta(meta);
        return stack;
    }

    static ItemDisplay spawn(Location at, ItemStack item) {
        Location location = at.clone();
        location.setPitch(0);
        return location.getWorld().spawn(location, ItemDisplay.class, display -> {
            display.setItemStack(item);
            display.setPersistent(false);
            display.setBrightness(new Display.Brightness(15, 15));
            display.setViewRange(3f);
            display.setTeleportDuration(2);
            display.setTransformation(transform(0, 0, 0, 0, 0.01f));
            display.addScoreboardTag(TAG);
        });
    }

    static Transformation transform(float x, float y, float z, float roll, float scale) {
        return new Transformation(new Vector3f(x, y, z), new Quaternionf().rotationZ(roll),
                new Vector3f(scale, scale, scale), new Quaternionf());
    }

    /** Smoothly moves a display to a new transformation over the given ticks. */
    static void tween(Display display, Transformation to, int ticks) {
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(ticks);
        display.setTransformation(to);
    }

    static Vector forward(float yaw) {
        double radians = Math.toRadians(yaw);
        return new Vector(-Math.sin(radians), 0, Math.cos(radians));
    }
}
