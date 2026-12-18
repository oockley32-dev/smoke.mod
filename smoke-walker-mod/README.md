# Smoke Walker (Fabric, Minecraft 1.21.1)

Get the item: craft it (coal in a plus shape around glass) or `/give @s smokemod:smoke_core`.
It only needs to be in your inventory.

| Key | Power |
|-----|-------|
| R | Smoke Form: fly, shrink to 0.6 blocks, seep through bars, panes, fences, leaves, doors |
| G | Surge: dash where you look |
| V (hold) | Grip: grab a mob, move it with your aim, let go to hurl it |
| B | Nova: blast, blind and slow everything nearby |

In smoke form, hits, arrows and falls do nothing. Fire and magic still hurt.

## Build the jar on GitHub
1. Put the contents of this folder at the root of a repository (include the hidden `.github` folder).
2. Open the Actions tab and wait for "build".
3. Download the `smokemod-jar` artifact and take `smokemod-1.0.0.jar` (not the sources one).
4. Put it in `mods/` with Fabric Loader and Fabric API for 1.21.1.

To build locally instead: JDK 25 and Gradle 9.8.2, then `gradle build`.
