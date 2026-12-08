# Flinch

Procedural hit reactions for Minecraft 1.12.2 (Forge). Creatures react where they're struck, from the direction
of the blow and with its force, driven by springs instead of fixed animations:

- the struck part is shoved hardest; the rest of the body follows a little (a chest hit moves the whole body)
- the head and arms whip, tails and necks trail, arms keep hanging while the body leans
- feet stay planted while Minecraft's own knockback pushes the creature, and step to catch it
- fists, blades, heavy weapons, blunt tools, arrows and explosions each feel different; heavy hits get a short hit-stop

Works with modded creatures by reading their models (head, body, arms, legs, chains such as tails, necks and wings).
Only how creatures are drawn changes: movement, knockback and hitboxes stay Minecraft's. Needed on the server
(it sends the hits) and on each player's game.

`/flinch debug` shows how the creature under the crosshair was read (with F3); `/flinch report` writes every
creature nearby, part by part, to `flinch-report.txt`.

Every push builds on GitHub (jar on the `builds-flinch` branch) and runs an in-game test with vanilla, Scape and
Run: Parasites, Ice and Fire and Lycanites creatures, recorded as short videos on the `test-results-flinch` branch.
