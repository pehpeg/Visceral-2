# Changelog

## 1.0.0
First version, rebuilt from the ground up (Visceral 1 was client-side only).
- Server-side and synced: hits, limbs coming off, deaths, bodies and loot are decided by the server and
  sent to every player nearby.
- Your game tells the server which part of the real model you're aiming at.
- Hit reactions: the part hit is thrown away from the blow, the body leans away, the head whips.
- Limbs come off from damage to that limb or from crits: sliced in half (blades), chopped near the
  joint (axes) or torn off (blunt, arrows). Stumps get a pixel flesh-and-bone cap and bleed.
- Heads come off or are sliced in half; skulls and torsos are crushed open.
- Ragdoll bodies built from each creature's model: players pass through them, can hit them about
  and cut them up, and right-click to harvest their loot (or vanilla drops with `harvestBodies=false`).
- Bodies, loose parts and blood go away after their configured times.
- Pixel blood: stains on the 16x16 block grid, runs down walls, ceiling drips, pools, drying, fading.
- Hit sounds and effects: slash streaks, impact rings, crit bursts, camera shake on your crits.
- Ice and Fire dragons keep their own bodies and harvesting.
