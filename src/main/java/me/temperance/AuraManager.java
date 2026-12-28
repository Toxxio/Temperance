package me.temperance;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/** The balance and halo floating behind the wielder, plus the action bar HUD. */
final class AuraManager {
    private static final float SIZE = 0.6f;
    private static final float HALO = 0.75f;

    private static final class Aura {
        private ScaleRig rig;
        private ItemDisplay halo;
        private Location last;
        private int age;

        private void remove() {
            rig.remove();
            halo.remove();
        }
    }

    private final TemperancePlugin plugin;
    private final Judgement judgement;
    private final Equilibrium equilibrium;
    private final Map<UUID, Aura> auras = new HashMap<>();
    private int ticks;

    AuraManager(TemperancePlugin plugin, Judgement judgement, Equilibrium equilibrium) {
        this.plugin = plugin;
        this.judgement = judgement;
        this.equilibrium = equilibrium;
    }

    void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    private void tick() {
        ticks++;
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean wielding = plugin.isWielding(player);
            boolean show = wielding && plugin.getConfig().getBoolean("aura.enabled", true)
                    && !player.isInvisible() && !player.hasPotionEffect(PotionEffectType.INVISIBILITY)
                    && !player.isGliding() && !player.isSwimming() && !player.isSleeping();
            UUID id = player.getUniqueId();
            Aura aura = auras.get(id);
            if (aura != null && (!show || !aura.rig.isValid() || !aura.halo.isValid()
                    || !aura.halo.getWorld().equals(player.getWorld()))) {
                aura.remove();
                auras.remove(id);
                aura = null;
            }
            if (show) {
                if (aura == null) {
                    aura = create(player);
                    auras.put(id, aura);
                }
                update(player, aura);
            }
            if (wielding && ticks % 4 == 0) {
                hud(player);
            }
        }
        auras.entrySet().removeIf(entry -> {
            if (Bukkit.getPlayer(entry.getKey()) != null) {
                return false;
            }
            entry.getValue().remove();
            return true;
        });
    }

    private Aura create(Player player) {
        Location at = player.getLocation().add(0, 2.2, 0);
        Aura aura = new Aura();
        aura.rig = new ScaleRig(at, SIZE, false);
        aura.halo = Fx.spawn(at, Fx.model("halo"));
        player.getWorld().playSound(player.getLocation(), "minecraft:block.amethyst_block.chime", 1.2f, 0.6f);
        return aura;
    }

    private void update(Player player, Aura aura) {
        Location location = player.getLocation();
        Vector lead = new Vector();
        if (aura.last != null && aura.last.getWorld().equals(location.getWorld())) {
            lead = location.toVector().subtract(aura.last.toVector()).multiply(1.6); // hides network lag
            if (lead.lengthSquared() > 4) {
                lead = new Vector();
            }
        }
        aura.last = location;
        float yaw = player.getBodyYaw();
        double sink = player.isSneaking() ? -0.3 : 0;
        aura.rig.moveTo(behind(location, lead, yaw, -0.45, 2.2 + sink));
        aura.halo.teleport(behind(location, lead, yaw, -0.6, 1.45 + sink));

        int age = aura.age++;
        if (age % 10 == 2) {
            aura.rig.pose((float) Math.sin(age / 25.0) * 6f, 1f, 10);
            Fx.tween(aura.halo, Fx.transform(0, 0, 0, (float) Math.toRadians(age * 0.6), HALO), 10);
        }
        if (age % 8 == 0 && age > 10) {
            player.getWorld().spawnParticle(Particle.END_ROD, aura.rig.pan(age % 16 == 0 ? 1 : -1),
                    1, 0.1, 0.05, 0.1, 0.002);
        }
    }

    private static Location behind(Location base, Vector lead, float yaw, double offset, double up) {
        Location location = base.clone().add(lead).add(Fx.forward(yaw).multiply(offset)).add(0, up, 0);
        location.setYaw(yaw);
        location.setPitch(0);
        return location;
    }

    private void hud(Player player) {
        double total = Math.max(1, plugin.getConfig().getInt("judgement.cooldown-seconds", 45));
        double left = judgement.cooldownLeft(player.getUniqueId()) / 1000.0;
        int filled = left <= 0 ? 10 : Math.max(0, Math.min(10, (int) ((1 - left / total) * 10)));
        String meter = "<gold>" + "▮".repeat(filled) + "<dark_gray>" + "▮".repeat(10 - filled);
        String state = judgement.isWeighing(player.getUniqueId()) ? "<aqua><bold>WEIGHING…</bold>"
                : left > 0 ? "<yellow><bold>SETTLING " + (int) Math.ceil(left) + "s</bold>"
                : "<green><bold>JUDGEMENT READY</bold>";
        int weighed = equilibrium.countFor(player.getUniqueId());
        String extra = weighed > 0 ? " <aqua>EQUILIBRIUM ×" + weighed : "";
        player.sendActionBar(Fx.mm(state + " <white><font:temperance:icons>\uE001</font></white> " + meter + extra));
    }
}
