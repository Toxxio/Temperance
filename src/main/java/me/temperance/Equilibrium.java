package me.temperance;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Passive: a better armed player wears a copy of the holder's armor. Their own armor is stored in their
 * player file (same file as their inventory, so a crash cannot separate the two) and always comes back.
 */
final class Equilibrium implements Listener {
    private static final EquipmentSlot[] ARMOR = {
            EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};

    private final TemperancePlugin plugin;
    private final NamespacedKey stash;
    private final NamespacedKey borrowed;
    private final Map<UUID, UUID> judges = new HashMap<>(); // weighed player -> holder
    private final Map<UUID, Integer> grace = new HashMap<>();
    private final Map<UUID, List<ItemStack>> returned = new HashMap<>(); // originals added to death drops

    Equilibrium(TemperancePlugin plugin) {
        this.plugin = plugin;
        stash = new NamespacedKey(plugin, "stored_armor");
        borrowed = new NamespacedKey(plugin, "borrowed");
    }

    void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 5L);
    }

    int countFor(UUID holder) {
        return (int) judges.values().stream().filter(holder::equals).count();
    }

    void restoreAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            restore(player);
        }
    }

    private boolean isWeighed(Player player) {
        return player.getPersistentDataContainer().has(stash, PersistentDataType.BYTE_ARRAY);
    }

    private void tick() {
        boolean enabled = plugin.getConfig().getBoolean("passive.enabled", true);
        double radius = plugin.getConfig().getDouble("passive.radius", 12);
        double release = Math.max(radius, plugin.getConfig().getDouble("passive.release-radius", 16));
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isWeighed(player) && !player.isDead()) {
                maintain(player, enabled, release);
            }
        }
        if (!enabled) {
            return;
        }
        for (Player holder : Bukkit.getOnlinePlayers()) {
            if (!plugin.isWielding(holder)) {
                continue;
            }
            double mine = score(holder);
            for (Player other : holder.getWorld().getPlayers()) {
                if (eligible(other, holder)
                        && other.getLocation().distanceSquared(holder.getLocation()) <= radius * radius
                        && score(other) > mine + 0.5) {
                    weigh(other, holder);
                }
            }
        }
    }

    private static boolean survival(Player player) {
        return player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
    }

    private boolean eligible(Player player, Player holder) {
        return !player.equals(holder) && !player.isDead() && !player.isGliding() && survival(player)
                && !isWeighed(player) && !plugin.isWielding(player) && holder.canSee(player);
    }

    private void weigh(Player player, Player holder) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] originals = new ItemStack[ARMOR.length];
        for (int i = 0; i < ARMOR.length; i++) {
            ItemStack item = inventory.getItem(ARMOR[i]);
            originals[i] = isEmpty(item) ? ItemStack.empty() : item.clone();
        }
        player.getPersistentDataContainer().set(stash, PersistentDataType.BYTE_ARRAY,
                ItemStack.serializeItemsAsBytes(originals));
        for (EquipmentSlot slot : ARMOR) {
            inventory.setItem(slot, null); // they live in the stash now, so mirror() must not hand them back
        }
        judges.put(player.getUniqueId(), holder.getUniqueId());
        mirror(player, holder);
        player.sendMessage(Fx.mm("<gold>⚖ <yellow>Equilibrium: <gray>you were armed beyond " + holder.getName()
                + ". Your armor returns when you part ways."));
        player.playSound(player.getLocation(), "minecraft:block.chain.place", 1f, 0.6f);
        player.getWorld().spawnParticle(Particle.END_ROD, player.getLocation().add(0, 1, 0), 30, 0.4, 0.7, 0.4, 0.02);
    }

    private void maintain(Player player, boolean enabled, double release) {
        UUID id = player.getUniqueId();
        UUID judge = judges.get(id);
        Player holder = judge == null ? null : Bukkit.getPlayer(judge);
        boolean keep = enabled && holder != null && !holder.isDead() && survival(player)
                && !plugin.isWielding(player) && holder.getWorld().equals(player.getWorld())
                && holder.getLocation().distanceSquared(player.getLocation()) <= release * release;
        if (keep && plugin.isWielding(holder)) {
            grace.remove(id);
        } else if (keep) {
            keep = grace.merge(id, 5, Integer::sum) <= 60; // a quick hotbar swap does not count
        }
        if (!keep) {
            restore(player);
            return;
        }
        mirror(player, holder);
        sweep(player);
    }

    private void mirror(Player player, Player holder) {
        PlayerInventory inventory = player.getInventory();
        for (EquipmentSlot slot : ARMOR) {
            ItemStack wanted = borrow(holder.getInventory().getItem(slot));
            ItemStack current = inventory.getItem(slot);
            if (!isEmpty(current) && !isBorrowed(current)) {
                give(player, current.clone()); // they slipped something on: hand it back, never delete it
                inventory.setItem(slot, null);
                current = null;
            }
            boolean same = wanted == null ? isEmpty(current) : !isEmpty(current) && current.isSimilar(wanted);
            if (!same) {
                inventory.setItem(slot, wanted);
            }
        }
    }

    private ItemStack borrow(ItemStack item) {
        if (isEmpty(item)) {
            return null;
        }
        ItemStack copy = item.clone();
        ItemMeta meta = copy.getItemMeta();
        meta.getPersistentDataContainer().set(borrowed, PersistentDataType.BYTE, (byte) 1);
        meta.setUnbreakable(true);
        if (meta instanceof Damageable damageable) {
            damageable.setDamage(0);
        }
        List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.add(Fx.mm("<!italic><gold>⚖ Borrowed from the Balance"));
        meta.lore(lore);
        copy.setItemMeta(meta);
        return copy;
    }

    void restore(Player player) {
        UUID id = player.getUniqueId();
        judges.remove(id);
        grace.remove(id);
        byte[] data = player.getPersistentDataContainer().get(stash, PersistentDataType.BYTE_ARRAY);
        if (data == null) {
            return;
        }
        ItemStack[] originals = ItemStack.deserializeItemsFromBytes(data); // fails before anything is touched
        PlayerInventory inventory = player.getInventory();
        List<ItemStack> extras = new ArrayList<>();
        for (int i = 0; i < ARMOR.length; i++) {
            ItemStack current = inventory.getItem(ARMOR[i]);
            if (!isEmpty(current) && !isBorrowed(current)) {
                extras.add(current.clone());
            }
            inventory.setItem(ARMOR[i], originals[i].isEmpty() ? null : originals[i]);
        }
        player.getPersistentDataContainer().remove(stash);
        sweep(player);
        extras.forEach(item -> give(player, item));
    }

    /** Borrowed pieces are only copies: any found outside a weighed player's armor slots is deleted. */
    private void sweep(Player player) {
        PlayerInventory inventory = player.getInventory();
        boolean weighed = isWeighed(player);
        ItemStack[] contents = inventory.getContents();
        for (int i = 0; i < contents.length; i++) {
            boolean armorSlot = i >= 36 && i <= 39;
            if (!(weighed && armorSlot) && isBorrowed(contents[i])) {
                inventory.setItem(i, null);
            }
        }
        if (isBorrowed(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
    }

    private static void give(Player player, ItemStack item) {
        player.getInventory().addItem(item).values()
                .forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
    }

    private static boolean isEmpty(ItemStack item) {
        return item == null || item.isEmpty();
    }

    private boolean isBorrowed(ItemStack item) {
        return !isEmpty(item) && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(borrowed, PersistentDataType.BYTE);
    }

    private static boolean wearable(ItemStack item) {
        if (isEmpty(item)) {
            return false;
        }
        String name = item.getType().name();
        return name.endsWith("_HELMET") || name.endsWith("_CHESTPLATE") || name.endsWith("_LEGGINGS")
                || name.endsWith("_BOOTS") || name.endsWith("_HEAD") || name.endsWith("_SKULL")
                || name.equals("ELYTRA") || name.equals("CARVED_PUMPKIN");
    }

    // ------------------------------------------------------------------ how armed is someone

    private double score(Player player) {
        PlayerInventory inventory = player.getInventory();
        double total = 0;
        for (EquipmentSlot slot : ARMOR) {
            total += armorValue(inventory.getItem(slot));
        }
        double weapon = weaponValue(inventory.getItemInOffHand());
        for (int i = 0; i < 9; i++) {
            weapon = Math.max(weapon, weaponValue(inventory.getItem(i)));
        }
        return total + weapon;
    }

    private static double armorValue(ItemStack item) {
        if (isEmpty(item)) {
            return 0;
        }
        String name = item.getType().name();
        double base = name.startsWith("NETHERITE_") ? 6 : name.startsWith("DIAMOND_") ? 5
                : name.startsWith("IRON_") ? 3.5
                : name.startsWith("CHAINMAIL_") || name.startsWith("TURTLE_") ? 3
                : name.startsWith("GOLDEN_") || name.startsWith("COPPER_") ? 2.5
                : name.startsWith("LEATHER_") ? 1.5 : 0;
        int enchants = item.getEnchantments().values().stream().mapToInt(Integer::intValue).sum();
        return base + enchants * 0.5;
    }

    private double weaponValue(ItemStack item) {
        if (isEmpty(item)) {
            return 0;
        }
        if (TemperanceItem.is(item)) {
            return plugin.getConfig().getDouble("weapon.damage", 9) + sharpness(item);
        }
        String name = item.getType().name();
        int tier = name.startsWith("NETHERITE_") ? 4 : name.startsWith("DIAMOND_") ? 3
                : name.startsWith("IRON_") ? 2
                : name.startsWith("STONE_") || name.startsWith("COPPER_") ? 1 : 0;
        double damage;
        if (name.endsWith("_SWORD") || name.endsWith("_SPEAR")) {
            damage = 4 + tier;
        } else if (name.endsWith("_AXE")) {
            damage = tier == 4 ? 10 : tier == 0 ? 7 : 9;
        } else if (name.equals("MACE") || name.equals("TRIDENT") || name.equals("CROSSBOW")) {
            damage = 9;
        } else if (name.equals("BOW")) {
            damage = 6 + 1.5 * item.getEnchantmentLevel(Enchantment.POWER);
        } else {
            return 0;
        }
        return damage + sharpness(item);
    }

    private static double sharpness(ItemStack item) {
        int level = item.getEnchantmentLevel(Enchantment.SHARPNESS);
        return level > 0 ? 0.5 * level + 0.5 : 0;
    }

    /** A weighed player never hits harder than Temperance does. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWeighedHit(EntityDamageByEntityEvent event) {
        Entity source = event.getDamager();
        if (source instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            source = shooter;
        }
        if (!(source instanceof Player player) || !isWeighed(player)
                || !plugin.getConfig().getBoolean("passive.cap-damage", true)) {
            return;
        }
        double cap = plugin.getConfig().getDouble("weapon.damage", 9) * (event.isCritical() ? 1.5 : 1);
        if (event.getDamage() > cap) {
            event.setDamage(cap);
        }
    }

    // ------------------------------------------------------------------ nothing gets lost or duplicated

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        restore(event.getPlayer()); // left over from a crash
        sweep(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        restore(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeathEarly(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (!isWeighed(player) || event.getKeepInventory()) {
            return;
        }
        event.getDrops().removeIf(this::isBorrowed);
        List<ItemStack> originals = originals(player);
        event.getDrops().addAll(originals);
        returned.put(player.getUniqueId(), originals);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeathLate(PlayerDeathEvent event) {
        Player player = event.getEntity();
        List<ItemStack> added = returned.remove(player.getUniqueId());
        if (!isWeighed(player) || event.isCancelled()) {
            return;
        }
        if (event.getKeepInventory()) {
            if (added != null) {
                event.getDrops().removeIf(drop -> added.stream().anyMatch(item -> item == drop));
            }
            restore(player);
            return;
        }
        event.getDrops().removeIf(this::isBorrowed);
        if (added == null) {
            event.getDrops().addAll(originals(player));
        }
        player.getPersistentDataContainer().remove(stash);
        judges.remove(player.getUniqueId());
        sweep(player);
    }

    private List<ItemStack> originals(Player player) {
        List<ItemStack> list = new ArrayList<>();
        byte[] data = player.getPersistentDataContainer().get(stash, PersistentDataType.BYTE_ARRAY);
        if (data != null) {
            for (ItemStack item : ItemStack.deserializeItemsFromBytes(data)) {
                if (!item.isEmpty() && item.getEnchantmentLevel(Enchantment.VANISHING_CURSE) == 0) {
                    list.add(item);
                }
            }
        }
        return list;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !isWeighed(player)) {
            return;
        }
        ItemStack clicked = event.getCurrentItem();
        if (event.getSlotType() == InventoryType.SlotType.ARMOR || isBorrowed(clicked)
                || isBorrowed(event.getCursor()) || (event.isShiftClick() && wearable(clicked))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && isWeighed(player) && event.getRawSlots().stream()
                .anyMatch(slot -> event.getView().getSlotType(slot) == InventoryType.SlotType.ARMOR)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEquip(PlayerInteractEvent event) {
        if (event.getAction().isRightClick() && wearable(event.getItem()) && isWeighed(event.getPlayer())) {
            event.setUseItemInHand(Event.Result.DENY); // right-click swapping would pull the copy into a hand
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (isBorrowed(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (isBorrowed(event.getEntity().getItemStack())) {
            event.setCancelled(true);
        }
    }
}
