# Purrsi 1.5.0 — Visual Experience Overhaul

## Product goal
Make the next version visibly feel like a new product experience. The priority is the interface: stronger visual hierarchy, a polished home dashboard, clearer live states, better spacing, and more useful touch-first actions while preserving Purrsi's existing features and selectable skin identities.

## Implemented in the current visual pass
- Rebuilt the shared home command center as a prominent, skin-aware dashboard card.
- Added a high-contrast live status pill with distinct listening, speaking, thinking, error, and ready states.
- Added an animated-looking energy gauge rendered with Compose Canvas, driven by the actual energy value.
- Reorganized the primary Talk, Chat, and Studio actions into a full-width touch-friendly action row.
- Added compact Level, Bond XP, and Mood metrics with skin-derived colors.
- Improved home vertical rhythm and consistent spacing without removing the per-skin home layouts.
- Kept Persian/English strings, RTL/LTR behavior, live-region semantics, and existing action callbacks.
- Added skin-accented gradient surfaces to the Dynamic Island's main pill and detached activity bubbles, so live states carry their own visual accent without replacing the selected island skin or its texture.

## Next visual work
### 1. Home and navigation
- Redesign the app header and tab/navigation system for clearer active states and stronger visual identity.
- Refine each skin's hero area, quick tiles, status surfaces, and bottom dock as a coherent screen rather than isolated widgets.
- Add responsive behavior for compact phones, landscape, and large accessibility font scales.

### 2. Dynamic Island
- Add a consistent live-accent treatment to the main pill and detached activity bubbles (implemented in this pass).
- Continue refining compact and expanded activity hierarchy, typography, action affordances, and transitions.
- Improve the visual treatment of media, timer, navigation, voice, captions, recording, and pet/game states.
- Preserve window sizing safeguards and avoid per-frame WindowManager relayout.

### 3. Shared visual system
- Normalize typography scale, card radii, borders, elevation/glow, icon sizing, and motion timing.
- Give every selectable skin a coherent visual language while retaining its own palette and signature treatment.
- Improve empty, loading, permission, and error states so they feel designed rather than incidental.

## Validation requirements
- Release build and complete Robolectric suite pass.
- Persian RTL and English LTR layouts render correctly.
- All selectable skins retain their identity and remain readable.
- Primary actions invoke their existing callbacks.
- Small screens, landscape, and large font scales remain usable.
- TalkBack announces live assistant status without repeated noisy announcements.
- Dynamic Island interactions are regression-tested.
- ARM64 APK installs and core flows are tested on a physical device.

## Release policy
This visual pass is development work, not a public release. Do not publish until CI passes, the PR is merged through the repository's normal path, and physical-device/accessibility checks are complete.

## Lightweight visual inspection workflow
- Use the existing Robolectric + Roborazzi screenshot harness; do not boot a full emulator just to inspect layout.
- The Android CI workflow uploads a `skin-shots` artifact containing the generated home, chat, hub, settings, studio, and theme screenshots for the available skins, plus the test report.
- Download and inspect the artifact after each UI-focused CI run. Review a montage first, then inspect individual screens at native resolution.
- Review Persian RTL and English LTR, compact widths, and increased font scale. Prioritize clipped text, overlapping controls, weak contrast, inconsistent spacing, and touch targets below 48dp.
- Keep screenshot capture deterministic and treat the screenshots as a visual review aid; they do not replace interaction tests or physical-device validation.
- Current navigation polish adds a short spring-settled scale/fade to the selected skin tab, without changing skin-specific colors or tab semantics.
