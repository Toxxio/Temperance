package me.temperance;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

public final class TemperancePlugin extends JavaPlugin implements Listener, TabExecutor {
    private Equilibrium equilibrium;
    private Judgement judgement;
    private AuraManager aura;
    private final Set<UUID> summoning = new HashSet<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        TemperanceItem.init(this);
        equilibrium = new Equilibrium(this);
        judgement = new Judgement(this);
        aura = new AuraManager(this, judgement, equilibrium);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(equilibrium, this);
        getServer().getPluginManager().registerEvents(judgement, this);
        PluginCommand command = Objects.requireNonNull(getCommand("temperance"));
        command.setExecutor(this);
        command.setTabCompleter(this);
        equilibrium.start();
        judgement.start();
        aura.start();
    }

    @Override
    public void onDisable() {
        if (equilibrium != null) {
            equilibrium.restoreAll(); // everyone gets their real gear back
        }
        if (judgement != null) {
            judgement.shutdown();
        }
        for (World world : getServer().getWorlds()) {
            for (ItemDisplay display : world.getEntitiesByClass(ItemDisplay.class)) {
                if (display.getScoreboardTags().contains(Fx.TAG)) {
                    display.remove();
                }
            }
        }
    }

    boolean isWielding(Player player) {
        return !player.isDead() && player.getGameMode() != GameMode.SPECTATOR
                && (TemperanceItem.is(player.getInventory().getItemInMainHand())
                || TemperanceItem.is(player.getInventory().getItemInOffHand()));
    }

    @EventHandler
    public void onCommandCase(PlayerCommandPreprocessEvent event) {
        String typed = event.getMessage(); // lets /Temperance work too
        if (typed.regionMatches(true, 0, "/temperance", 0, 11)) {
            event.setMessage("/temperance" + typed.substring(11));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("temperance.admin")) {
            sender.sendMessage(Fx.mm("<dark_red>⚖ <red><bold>The Balance does not answer to you."));
            if (sender instanceof Player player) {
                player.playSound(player.getLocation(), "minecraft:block.chain.break", 1f, 0.5f);
            }
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            judgement.reload();
            sender.sendMessage(Fx.mm("<gold>⚖ Temperance reloaded."));
            return true;
        }
        Player target = args.length > 0 ? Bukkit.getPlayerExact(args[0])
                : sender instanceof Player self ? self : null;
        if (target == null) {
            sender.sendMessage(Fx.mm("<red>Usage: /temperance [online player | reload]"));
            return true;
        }
        summon(target);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1 || !sender.hasPermission("temperance.admin")) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        options.add("reload");
        Bukkit.getOnlinePlayers().forEach(player -> options.add(player.getName()));
        options.removeIf(option -> !option.toLowerCase().startsWith(args[0].toLowerCase()));
        return options;
    }

    /** The relic descends from a halo of light before it lands in your hands. */
    private void summon(Player player) {
        if (!summoning.add(player.getUniqueId())) {
            return;
        }
        float yaw = player.getLocation().getYaw();
        Location spot = player.getEyeLocation().add(Fx.forward(yaw).multiply(2.4));
        spot.setYaw(yaw + 180);
        ItemDisplay weapon = Fx.spawn(spot, TemperanceItem.create(this));
        ItemDisplay halo = Fx.spawn(spot.clone().add(Fx.forward(yaw).multiply(0.4)), Fx.model("halo"));
        new BukkitRunnable() {
            private int tick;

            @Override
            public void run() {
                if (!player.isOnline() || !weapon.isValid()) {
                    end();
                    return;
                }
                if (tick == 2) {
                    Fx.tween(weapon, Fx.transform(0, 1.8f, 0, 0, 0.8f), 6);
                    Fx.tween(halo, Fx.transform(0, 0, 0, 0, 1.2f), 16);
                    player.getWorld().playSound(spot, "minecraft:block.beacon.activate", 1.5f, 1.4f);
                }
                if (tick == 9) {
                    Fx.tween(weapon, Fx.transform(0, 0, 0, 0, 0.8f), 30);
                }
                if (tick == 20) {
                    Fx.tween(halo, Fx.transform(0, 0, 0, 1.57f, 1.2f), 24);
                }
                double angle = tick * 0.35;
                player.getWorld().spawnParticle(Particle.END_ROD,
                        spot.clone().add(Math.cos(angle), -1.2 + tick * 0.05, Math.sin(angle)), 2, 0, 0, 0, 0.01);
                if (++tick >= 46) {
                    player.getInventory().addItem(TemperanceItem.create(TemperancePlugin.this)).values()
                            .forEach(item -> player.getWorld().dropItem(player.getLocation(), item)
                                    .setOwner(player.getUniqueId()));
                    player.showTitle(Title.title(
                            Fx.mm("<gradient:#fff3b0:#e0a43a:#8ff0ff><bold>TEMPERANCE"),
                            Fx.mm("<gray><italic>The Balance has chosen you."),
                            Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(2), Duration.ofMillis(800))));
                    player.getWorld().playSound(player.getLocation(), "minecraft:block.bell.use", 2f, 0.6f);
                    player.getWorld().playSound(player.getLocation(), "minecraft:ui.toast.challenge_complete", 1f, 0.9f);
                    end();
                }
            }

            private void end() {
                weapon.remove();
                halo.remove();
                summoning.remove(player.getUniqueId());
                cancel();
            }
        }.runTaskTimer(this, 0L, 1L);
    }
}
