# Purrsi UI audit — 2.0.0

A surface-by-surface audit of the user interface, what is wrong with each one, and the single
primitive that fixes it. The rule for this release: **no screen may invent its own behaviour.**
Sheets, presses, transitions and spacing come from one place each, so the app stops looking like
thirteen apps holding hands.

## What was found

| Surface | Problem | Fix |
|---|---|---|
| 7 sheets (settings, studio, pet, see, clip, theme picker, spot-light) | each had its own `AnimatedVisibility` with a different duration, a different enter offset (`it / 3`, `it / 2`), no scrim fade, no drag-to-dismiss, and four different corner radii. One had a scroll but no close affordance in reach | one `DexSheet` primitive: scrim + spring slide + drag handle + drag-to-dismiss + shared radius/padding/height cap, all from `DexMetrics` and `DexMotion` |
| every button, tile, dock icon, sheet row | `Modifier.clickable` with no press feedback: the only signal was the system ripple, which is invisible on most of the dark themes. Touch felt dead on 9 of 13 themes | one `dexPress()` modifier: 0.96 scale on tap, 110 ms in / 160 ms out, a haptic tick, and a soft accent glow; honours reduced motion |
| tab switching | instant content swap; the only animation was the stage's own entrance | `AnimatedContent` with a short shared-axis transition (fade + 8dp rise), 220 ms enter / 160 ms exit from `DexMotion` |
| lists (shop, hub cards, faith cards) | everything appears at once | staggered entrance: 40 ms per item, capped at 6 items, zeroed by reduced motion |
| hero / pet card | static after the entrance | slow breathing scale (4.2 s, 1.5 %) and a one-shot pulse on state change, both suppressed by reduced motion and by the battery-calm flag |
| text sizes | 9 / 10 / 11.5 / 12.5 / 13 sp mixed inside one card | the `DexMetrics.Type` ladder only (10 / 11 / 13 / 14 / 17 / 22 / 28), Persian at +6 % |
| touch targets | 34–48 dp mixed | `DexMetrics.Touch` (48 dp minimum, 40 dp dense only inside the island) |
| spacing | 5 / 7 / 9 / 11 / 12 / 14 dp | the 4 dp grid (`DexMetrics.Space`), 2 dp hairline |
| icon sizes | 11 / 12 / 13 / 15 / 16 / 17 / 18 / 19 / 20 dp | the 4 dp icon ladder (12 / 14 / 16 / 20 / 24) |

## The primitives

1. `ui/DexMotion.kt` — durations, springs, reduced-motion gate (already existed; now the only source).
2. `ui/DexMetrics.kt` — space, touch, icons, type, radii (added in 1.9.2; now used everywhere).
3. `ui/DexPress.kt` — the press/hover behaviour for anything tappable.
4. `ui/DexSheet.kt` — the one bottom sheet.
5. `ui/DexStagger.kt` — list entrance.

## Non-negotiables carried over

- Nothing scrolls unless the content genuinely cannot fit; a card is never cut.
- No dead taps: every tappable thing does something or is not drawn.
- Every control has a content description and a state description where it toggles.
- Reduced motion removes the movement but never the state change.
- Persian and English are both first-class: no string is hard-coded in one language inside the other's
  branch.
