package me.temperance;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.util.Vector;

/** A balance made of item displays that all share one pivot point. Used by the aura and the judgement. */
final class ScaleRig {
    private static final float HALF_ARM = 22f / 16f; // pivot to hook, in blocks at size 1
    private static final float PAN_DROP = 15f / 16f; // hook to pan surface
    private static final float PILLAR = 22f / 16f;   // pivot to the foot of the pillar
    static final float HEIGHT = 28f / 16f;           // pivot to ground when the base is shown

    private final float size;
    private final ItemDisplay pillar;
    private final ItemDisplay beam;
    private final ItemDisplay left;
    private final ItemDisplay right;
    private final ItemDisplay base;
    private ItemDisplay heart;
    private ItemDisplay feather;
    private Location pivot;
    private float tilt;
    private float scale = 0.01f;

    ScaleRig(Location pivot, float size, boolean withBase) {
        this.size = size;
        this.pivot = pivot.clone();
        pillar = Fx.spawn(pivot, Fx.model("scale_pillar"));
        beam = Fx.spawn(pivot, Fx.model("scale_beam"));
        left = Fx.spawn(pivot, Fx.model("scale_pan"));
        right = Fx.spawn(pivot, Fx.model("scale_pan"));
        base = withBase ? Fx.spawn(pivot, Fx.model("scale_base")) : null;
    }

    /** A positive tilt (degrees) raises the left arm, where the heart sits. */
    void pose(float degrees, float newScale, int ticks) {
        tilt = (float) Math.toRadians(degrees);
        scale = newScale;
        float s = size * scale;
        float dx = HALF_ARM * (float) Math.cos(tilt) * s;
        float dy = HALF_ARM * (float) Math.sin(tilt) * s;
        Fx.tween(pillar, Fx.transform(0, 0, 0, 0, s), ticks);
        Fx.tween(beam, Fx.transform(0, 0, 0, tilt, s), ticks);
        Fx.tween(left, Fx.transform(dx, dy, 0, 0, s), ticks);
        Fx.tween(right, Fx.transform(-dx, -dy, 0, 0, s), ticks);
        if (base != null) {
            Fx.tween(base, Fx.transform(0, -PILLAR * s, 0, 0, s), ticks);
        }
        if (heart != null) {
            float h = 0.7f * s;
            Fx.tween(heart, Fx.transform(dx, dy - PAN_DROP * s + 0.3f * h, 0, 0, h), ticks);
        }
        if (feather != null) {
            float f = 0.6f * s;
            Fx.tween(feather, Fx.transform(-dx, -dy - PAN_DROP * s + 0.42f * f, 0, 0, f), ticks);
        }
    }

    void addLoads() {
        heart = Fx.spawn(pivot, Fx.model("heart_soul"));
        feather = Fx.spawn(pivot, Fx.model("feather"));
    }

    void setHeart(String model, Color glow) {
        if (heart == null) {
            return;
        }
        heart.setItemStack(Fx.model(model));
        heart.setGlowColorOverride(glow);
        heart.setGlowing(true);
    }

    /** World position of a pan: +1 is the heart's side, -1 the feather's. */
    Location pan(int side) {
        float s = size * scale;
        double radians = Math.toRadians(pivot.getYaw());
        Vector toLeft = new Vector(Math.cos(radians), 0, Math.sin(radians));
        return pivot.clone()
                .add(toLeft.multiply(side * HALF_ARM * Math.cos(tilt) * s))
                .add(0, side * HALF_ARM * Math.sin(tilt) * s - PAN_DROP * s, 0);
    }

    void moveTo(Location to) {
        pivot = to.clone();
        pivot.setPitch(0);
        for (ItemDisplay part : new ItemDisplay[]{pillar, beam, left, right, base, heart, feather}) {
            if (part != null) {
                part.teleport(pivot);
            }
        }
    }

    boolean isValid() {
        return pillar.isValid() && beam.isValid();
    }

    void remove() {
        for (ItemDisplay part : new ItemDisplay[]{pillar, beam, left, right, base, heart, feather}) {
            if (part != null) {
                part.remove();
            }
        }
    }
}
