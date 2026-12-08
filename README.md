# Vesper

Light post-processing shaders for Minecraft 1.12.2 (Forge), made for heavy modpacks like RLCraft Dregora.

- **Ambient occlusion**: soft contact shadows where blocks meet
- **Bloom**: glow around torches, lava, glowstone and the sun
- **Light shafts**: rays from the sun and moon through trees, clouds and terrain
- **Atmosphere**: distance and valley haze tinted by the sun
- **Color grading**: Dark Fantasy (default), Natural, Warm, Grim, Vivid or your own numbers, plus a vignette and grain
- **Dynamic lights**: torches and other light blocks in a hand, dropped light items, burning mobs, fireballs and blazes
  light their surroundings. Done in the shader, so no chunk is ever rebuilt (cheap with Relictium)
- **Indirect light**: light bouncing off nearby surfaces, and a soft rim-light outline on edges and creatures
- **Fullscreen resolution**: pick the monitor mode used in fullscreen (Relictium has no option for it)

It works on the finished image, so it runs alongside **Relictium/Vintagium** and **Simplify** instead of replacing
the world renderer. With Simplify it keeps off Simplify's keys and steps aside in Simplify's wireframe view; the
in-game test runs with Relictium and Simplify installed. No OptiFine or shader loader needed. Client only: servers don't need it.

## Use

- **F10** toggles the shaders (rebindable under Controls → Vesper shaders; F7 belongs to Simplify).
- **Resolution...** on the pause menu picks the fullscreen resolution.
- **Shaders...** at the top right of the pause menu, or Mods → Vesper → Config, opens the settings.
  Every effect has its own switch and strength; **Quality** (Low / Medium / High) sets the resolution and sample counts.
- **F3** shows what the effects cost in milliseconds per frame.

Shaders live in `assets/vesper/shaders` and can be replaced by a resource pack (F3+T reloads them).

## Builds

Every push builds on GitHub; the latest jar is on the `builds` branch. The in-game test runs with and without
Relictium and publishes screenshots to the `test-results-plain` and `test-results-relictium` branches.

The previous project in this repository, Visceral 2, is kept on the `visceral-2` branch.
