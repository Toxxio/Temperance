# ⚖ Temperance (Paper 26.3, Java 25)

## Build
1. Make a GitHub repo and upload everything in this folder (**Add file → Upload files**).
2. If `.github/workflows/build.yml` did not upload (dot folders are hidden on some computers),
   create it with **Add file → Create new file** and paste its content.
3. Open **Actions → Build**, download the `Temperance` artifact and put the jar in `plugins/`.

## Resource pack
Use `Temperance-ResourcePack.zip`, either in your own `resourcepacks` folder or for the whole server:
host the zip and set in `server.properties`:

    resource-pack=<direct download link>
    resource-pack-sha1=626b495031fcfe5ae7b09e0a988c5e7499bb8d47
    require-resource-pack=true

A server has one pack link. To combine it with another pack, copy `assets/temperance` into that pack.

## Play
- `/temperance` or `/temperance <player>`: ops only (`temperance.admin`). `/temperance reload`.
- **Equilibrium** (passive, weapon in hand): a better armed player within 12 blocks wears a copy of your
  four armor slots, empty slots included, and their hits are capped at Temperance's damage. Their armor
  returns when they are 16 blocks away, you put the weapon away for 3 s, or they die or log out.
- **Great Judgement** (sneak + left-click a player, 45 s cooldown): guilty if they swung at or hit you in
  the last 10 minutes. Guilty means every harmful effect for 30 s.

## Good to know
- Levitation lifts a guilty player about 27 blocks before the fall, and wither can kill.
  Add `levitation` or `wither` to `excluded-effects` to soften it.
- The sentence is applied directly, so no-PvP zones do not stop it.
- To test alone, set `judge-mobs: true`, let a mob hit you, then judge it.
