# Visceral 2

Gore for Minecraft 1.12.2 (Forge), synced between every player in the world. Install it on the
server **and** on every player's game (in single player it just goes in your `mods` folder).

## What it does

- **Synced:** the server decides where every hit landed, what comes off and how each creature dies,
  and tells every player nearby. Everyone sees the same limbs come off, the same bodies and the same
  loot.
- **Hit reactions:** the part you hit is knocked away from the blow (the head snaps back, an arm flies
  out) and the whole body leans away. Your game works out which part of the real model you're aiming
  at and tells the server, so the hit lands on that part.
- **Limbs:** a limb comes off once it has taken enough damage, or from a critical hit.
  - Blades **slice limbs in half** partway down; axes chop them off near the joint; blunt hits and
    arrows **tear** them off.
  - The stump keeps a pixel flesh-and-bone cap and spurts, then bleeds.
  - A creature that loses an arm loses what that hand held. One that loses a leg is slowed.
- **Heads and bodies:** blades take the head off (a sword crit can slice it in half); blunt blows and
  arrows **crush the skull**; heavy and critical killing blows and explosions **crush the torso open**.
  Losing the head kills.
- **Ragdolls:** dead creatures fall as ragdolls built from their own model, part by part, and tumble
  against the blocks. You walk straight through them, but you can **hit them about** and cut them up
  further.
- **Harvesting:** a body keeps its loot until you **right-click it**. Its belly opens and the loot comes
  out. Turn this off (`harvestBodies=false`) to get vanilla drops on death instead.
- **Clean-up:** bodies sink away after `bodySeconds` (loot still in them drops, or is lost, your
  choice), and loose parts and blood fade after their own times.
- **Pixel blood:** droplets fly as little pixel cubes and paint stains onto blocks on the same
  16×16 grid as the block textures. Blood runs down walls, drips from ceilings, pools under bodies,
  dries dark and crumbles away pixel by pixel.
- **Hit sounds and effects:** wet hits, crunches, slices, tears and bursts; slash streaks for
  blades, impact rings for blunt hits, a bright burst on crits, a little camera shake on your crits
  and kills.
- **Any creature, any mod:** body parts are read from each creature's own model, so modded
  creatures get all of it. Skeletons shed bone chips, golems sparks, blazes embers, slimes goo, and
  so on (`bloodTypes` in the config changes any of them).
- **Ice and Fire:** dragons keep their own death and body, so they're harvested the Ice and Fire way.
  They still bleed and react to hits. Other creatures can be added to `keepOwnBody`.

## Settings

`config/visceral2.cfg`, or Mods → Visceral 2 → Config. `gameplay` settings come from the server;
`visuals` are each player's own.

## Building

Every push builds on GitHub: open **Actions**, the latest **Build** run, and download **visceral2-jar**.
Locally: `gradlew build` (JDK 17+ runs the build), jar in `build/libs/`.

The `ingame-test` job starts the game with no screen, runs a scripted fight in a stone room and
pushes screenshots and a report to the `test-results` branch.
