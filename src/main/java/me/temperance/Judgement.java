package me.temperance;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/** The Great Judgement: the memory of who attacked whom, the giant balance and the sentence. */
final class Judgement implements Listener {
    private final TemperancePlugin plugin;
    /** attacker -> (victim -> last time they tried to hurt them) */
    private final Map<UUID, Map<UUID, Long>> aggression = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Long> lastSwing = new HashMap<>();
    private final Map<UUID, Ritual> rituals = new HashMap<>();
    private final Map<UUID, Integer> sentences = new HashMap<>(); // player -> ticks left
    private List<PotionEffectType> curses = List.of();

    Judgement(TemperancePlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    /** Every harmful effect the server knows, so new ones are picked up automatically. */
    void reload() {
        List<String> excluded = plugin.getConfig().getStringList("judgement.excluded-effects");
        Registry<PotionEffectType> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.MOB_EFFECT);
        List<PotionEffectType> list = new ArrayList<>();
        for (PotionEffectType type : registry) {
            if (type.getEffectCategory() == PotionEffectType.Category.HARMFUL && !type.isInstant()
                    && !excluded.contains(type.getKey().getKey())) {
                list.add(type);
            }
        }
        for (String name : plugin.getConfig().getStringList("judgement.extra-effects")) {
            PotionEffectType type = registry.get(NamespacedKey.minecraft(name.toLowerCase(Locale.ROOT)));
            if (type != null && !list.contains(type)) {
                list.add(type);
            }
        }
        curses = list;
    }

    void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::serveSentences, 10L, 10L);
    }

    void shutdown() {
        rituals.values().forEach(ritual -> ritual.rig.remove());
        rituals.clear();
        for (UUID id : sentences.keySet()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                player.setWorldBorder(null);
            }
        }
    }

    long cooldownLeft(UUID holder) {
        return Math.max(0, cooldowns.getOrDefault(holder, 0L) - System.currentTimeMillis());
    }

    boolean isWeighing(UUID holder) {
        return rituals.containsKey(holder);
    }

    // ------------------------------------------------------------------ who is guilty

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHit(EntityDamageByEntityEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.THORNS) {
            return; // thorns is not an attack
        }
        Entity attacker = event.getDamager();
        if (attacker instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            attacker = shooter;
        }
        remember(attacker, event.getEntity());
    }

    private void remember(Entity attacker, Entity victim) {
        if (attacker instanceof LivingEntity && victim instanceof Player && !attacker.equals(victim)) {
            aggression.computeIfAbsent(attacker.getUniqueId(), key -> new HashMap<>())
                    .put(victim.getUniqueId(), System.currentTimeMillis());
        }
    }

    private boolean isGuilty(UUID accused, UUID holder) {
        Map<UUID, Long> record = aggression.get(accused);
        Long when = record == null ? null : record.get(holder);
        long memory = plugin.getConfig().getLong("judgement.guilt-memory-seconds", 600) * 1000;
        return when != null && System.currentTimeMillis() - when <= memory;
    }

    // ------------------------------------------------------------------ casting

    @EventHandler(priority = EventPriority.HIGH)
    public void onAttackAttempt(PrePlayerAttackEntityEvent event) {
        Player player = event.getPlayer();
        remember(player, event.getAttacked()); // even a blocked attempt counts
        if (player.isSneaking() && TemperanceItem.is(player.getInventory().getItemInMainHand())) {
            event.setCancelled(true);
            cast(player, event.getAttacked());
        }
    }

    @EventHandler
    public void onLeftClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !event.getAction().isLeftClick()) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.isSneaking() || !TemperanceItem.is(player.getInventory().getItemInMainHand())) {
            return;
        }
        event.setCancelled(true);
        cast(player, null);
    }

    private void cast(Player holder, Entity aimed) {
        UUID id = holder.getUniqueId();
        long now = System.currentTimeMillis();
        Long last = lastSwing.put(id, now);
        if ((last != null && now - last < 300) || rituals.containsKey(id)) {
            return; // one swing can fire two events
        }
        long wait = cooldownLeft(id);
        if (wait > 0) {
            refuse(holder, "The scale is still settling (" + (wait + 999) / 1000 + "s)");
            return;
        }
        LivingEntity target = aimed instanceof LivingEntity living && judgeable(holder, living)
                ? living : aimedAt(holder);
        if (target == null) {
            refuse(holder, "No soul to weigh. Aim at someone.");
            return;
        }
        if (sentences.containsKey(target.getUniqueId())
                || rituals.values().stream().anyMatch(ritual -> ritual.target.equals(target))) {
            refuse(holder, "That soul is already on the scale.");
            return;
        }
        cooldowns.put(id, now + plugin.getConfig().getInt("judgement.cooldown-seconds", 45) * 1000L);
        Ritual ritual = new Ritual(holder, target);
        rituals.put(id, ritual);
        ritual.runTaskTimer(plugin, 0L, 1L);
    }

    private boolean judgeable(Player holder, LivingEntity entity) {
        if (entity.equals(holder) || entity.isDead()) {
            return false;
        }
        if (entity instanceof Player player) {
            return player.getGameMode() != GameMode.SPECTATOR && holder.canSee(player);
        }
        return !(entity instanceof ArmorStand) && plugin.getConfig().getBoolean("judgement.judge-mobs", false);
    }

    private LivingEntity aimedAt(Player holder) {
        Location eye = holder.getEyeLocation();
        double range = plugin.getConfig().getDouble("judgement.range", 24);
        RayTraceResult hit = holder.getWorld().rayTraceEntities(eye, eye.getDirection(), range, 0.8,
                entity -> entity instanceof LivingEntity living && judgeable(holder, living));
        if (hit != null && hit.getHitEntity() instanceof LivingEntity living && holder.hasLineOfSight(living)) {
            return living;
        }
        return null;
    }

    private void refuse(Player player, String why) {
        player.showTitle(Title.title(Component.empty(), Fx.mm("<red>⚖ " + why),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1200), Duration.ofMillis(300))));
        player.playSound(player.getLocation(), "minecraft:block.chain.break", 1f, 0.6f);
    }

    private static void title(Entity who, String main, String sub, int stayMillis) {
        if (who instanceof Player player) {
            player.showTitle(Title.title(Fx.mm(main), Fx.mm(sub), Title.Times.times(
                    Duration.ofMillis(150), Duration.ofMillis(stayMillis), Duration.ofMillis(700))));
        }
    }

    // ------------------------------------------------------------------ the sentence

    private void condemn(LivingEntity target) {
        int ticks = plugin.getConfig().getInt("judgement.sentence-seconds", 30) * 20;
        for (PotionEffectType type : curses) {
            target.addPotionEffect(new PotionEffect(type, ticks, 0));
        }
        if (target instanceof Player player) {
            sentences.put(player.getUniqueId(), ticks);
            redVignette(player);
        }
    }

    /** Milk, totems and relogging do not wash a sentence away: missing curses come back. */
    private void serveSentences() {
        for (Iterator<Map.Entry<UUID, Integer>> it = sentences.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Integer> entry = it.next();
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null || player.isDead()) {
                continue;
            }
            int left = entry.getValue() - 10;
            if (left <= 0) {
                it.remove();
                player.setWorldBorder(null);
                player.sendMessage(Fx.mm("<gold>⚖ <gray>Your sentence is served."));
                continue;
            }
            entry.setValue(left);
            for (PotionEffectType type : curses) {
                if (!player.hasPotionEffect(type)) {
                    player.addPotionEffect(new PotionEffect(type, left, 0));
                }
            }
            if (player.getWorldBorder() == null) {
                redVignette(player);
            }
            player.sendActionBar(Fx.mm("<dark_red><bold>⚖ GUILTY</bold> <red>" + (left + 19) / 20 + "s"));
        }
    }

    /** A private world border with a huge warning distance tints only this player's screen red. */
    private void redVignette(Player player) {
        WorldBorder real = player.getWorld().getWorldBorder();
        WorldBorder tint = Bukkit.createWorldBorder();
        tint.setCenter(real.getCenter());
        tint.setSize(real.getSize());
        tint.setWarningDistance(Integer.MAX_VALUE / 2);
        player.setWorldBorder(tint);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (sentences.remove(player.getUniqueId()) != null) {
            player.setWorldBorder(null);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (sentences.containsKey(player.getUniqueId())) {
            player.setWorldBorder(null); // comes back with the sentence on rejoin
        }
    }

    // ------------------------------------------------------------------ the ritual

    private final class Ritual extends BukkitRunnable {
        private final Player holder;
        private final LivingEntity target;
        private final Vector behind;
        private final ScaleRig rig;
        private final float size;
        private final float yaw;
        private double ground;
        private boolean guilty;
        private int tick;

        private Ritual(Player holder, LivingEntity target) {
            this.holder = holder;
            this.target = target;
            size = (float) plugin.getConfig().getDouble("judgement.size", 2.8);
            Vector away = target.getLocation().toVector().subtract(holder.getLocation().toVector()).setY(0);
            behind = away.lengthSquared() < 0.01 ? Fx.forward(holder.getLocation().getYaw()) : away.normalize();
            yaw = (float) Math.toDegrees(Math.atan2(behind.getX(), -behind.getZ())); // faces the holder
            ground = target.getLocation().getY();
            rig = new ScaleRig(pivot(), size, true);
        }

        private Location pivot() {
            Location at = target.getLocation().add(behind.clone().multiply(1.8));
            if (Math.abs(at.getY() - ground) > 2.5) {
                ground = at.getY();
            }
            at.setY(ground + ScaleRig.HEIGHT * size);
            at.setYaw(yaw);
            at.setPitch(0);
            return at;
        }

        @Override
        public void run() {
            if (!holder.isOnline() || holder.isDead() || !target.isValid() || target.isDead() || !rig.isValid()
                    || !target.getWorld().equals(holder.getWorld())) {
                if (tick <= 70) {
                    cooldowns.remove(holder.getUniqueId()); // no verdict, no cooldown
                }
                finish();
                return;
            }
            rig.moveTo(pivot());
            Location at = target.getLocation();
            World world = at.getWorld();
            int t = tick++;

            if (t == 2) {
                rig.pose(0, 1, 10);
                world.playSound(at, "minecraft:block.bell.resonate", 2f, 0.6f);
                world.playSound(at, "minecraft:block.beacon.activate", 1.5f, 0.7f);
                title(target, "<gold>⚖", "<gray><italic>Your soul is being weighed...", 2200);
            }
            if (t == 12) {
                rig.addLoads();
            }
            if (t == 14) {
                rig.pose(0, 1, 8);
                world.playSound(at, "minecraft:block.amethyst_block.chime", 2f, 0.8f);
            }
            if (t >= 22 && t < 70 && (t - 22) % 3 == 0) {
                float fade = 1f - (t - 22) / 90f;
                rig.pose((float) Math.sin((t - 22) * 0.22) * 15f * fade, 1, 3);
                if ((t - 22) % 6 == 0) {
                    world.playSound(at, "minecraft:block.note_block.hat", 1.5f, 0.6f + (t - 22) / 60f);
                }
            }
            if (t >= 16 && t < 70 && t % 2 == 0) { // the soul is drawn out toward the pan
                Location from = at.clone().add(0, target.getHeight() * 0.6, 0);
                Vector path = rig.pan(1).toVector().subtract(from.toVector());
                world.spawnParticle(Particle.SOUL_FIRE_FLAME, from.add(path.multiply((t % 20) / 20.0)),
                        3, 0.05, 0.05, 0.05, 0.001);
            }
            if (t == 70) {
                verdict(world, at);
            }
            if (guilty && t == 76) {
                rig.pose(-16, 1, 4);
            }
            if (guilty && t == 80) {
                rig.pose(-20, 1, 3);
                world.playSound(at, "minecraft:block.anvil.land", 1f, 0.5f);
            }
            if (t == 130) {
                rig.pose(guilty ? -20 : 0, 0.01f, 10);
                world.playSound(at, "minecraft:block.beacon.deactivate", 1.5f, 0.7f);
            }
            if (t >= 142) {
                finish();
            }
        }

        private void verdict(World world, Location at) {
            guilty = isGuilty(target.getUniqueId(), holder.getUniqueId());
            String name = target.getName();
            if (guilty) {
                rig.pose(-22, 1, 5);
                rig.setHeart("heart_guilty", Color.RED);
                world.strikeLightningEffect(at);
                world.playSound(at, "minecraft:block.anvil.land", 2f, 0.5f);
                world.playSound(at, "minecraft:entity.elder_guardian.curse", 1.5f, 0.8f);
                world.playSound(at, "minecraft:entity.wither.spawn", 0.5f, 0.7f);
                world.spawnParticle(Particle.DUST, at.clone().add(0, 1, 0), 90, 0.7, 1.0, 0.7,
                        new Particle.DustOptions(Color.fromRGB(150, 0, 20), 1.8f));
                title(target, "<dark_red><bold>GUILTY", "<red>The Balance has weighed your soul.", 3000);
                holder.sendMessage(Fx.mm("<gold>⚖ <white>" + name + " <gray>is <dark_red><bold>GUILTY"));
                Map<UUID, Long> record = aggression.get(target.getUniqueId());
                if (record != null) {
                    record.remove(holder.getUniqueId()); // the debt is paid by the sentence
                }
                condemn(target);
            } else {
                rig.pose(0, 1, 14);
                rig.setHeart("heart_innocent", Color.fromRGB(255, 210, 90));
                world.playSound(at, "minecraft:block.beacon.power_select", 1.5f, 1.4f);
                world.playSound(at, "minecraft:block.amethyst_block.chime", 2f, 1.3f);
                world.spawnParticle(Particle.END_ROD, at.clone().add(0, 1, 0), 40, 0.5, 0.8, 0.5, 0.03);
                title(target, "<gold><bold>INNOCENT", "<white>Your soul is lighter than the feather.", 3000);
                holder.sendMessage(Fx.mm("<gold>⚖ <white>" + name + " <gray>is <green><bold>INNOCENT"));
            }
        }

        private void finish() {
            rig.remove();
            cancel();
            rituals.remove(holder.getUniqueId());
        }
    }
}
