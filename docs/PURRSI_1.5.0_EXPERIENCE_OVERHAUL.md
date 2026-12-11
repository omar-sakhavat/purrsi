# Purrsi 1.5.0 — Experience Overhaul

## Product goal
Make the next version feel like a meaningful product upgrade, not a collection of invisible maintenance commits. Preserve the existing cat companion, Dynamic Island, offline tools, permissions model, language support, and selectable skins while making the home screen faster to understand and easier to operate.

## Workstreams

### 1. Home command center
- Add a shared assistant overview across every skin.
- Surface greeting/date, live assistant state, current status, and pet progression metrics.
- Put the three highest-frequency actions (voice, command/chat, studio) in a consistent, thumb-friendly action row.
- Keep skin palettes and typography intact; retain Persian RTL and English LTR.
- Keep status changes accessible through polite live-region semantics.

### 2. Dynamic Island interaction redesign
- Audit compact, expanded, split-activity, and event states as one coherent interaction system.
- Improve hierarchy and discoverability of media, timer, navigation, voice, captions, recording, and pet/game actions.
- Standardize touch targets, long-press/swipe affordances, haptics, and TalkBack labels.
- Preserve window sizing safeguards and avoid per-frame WindowManager relayout.

### 3. Visual system and navigation
- Normalize spacing, card radii, typography hierarchy, icon sizing, and motion timing.
- Improve home-to-tool navigation and active/selected states without removing existing skins.
- Verify small screens, large font scales, RTL, and landscape layouts.

### 4. Assistant capability quality
- Review voice/chat loading, error, retry, and permission states.
- Make offline vs online capability and network availability understandable.
- Ensure sensitive actions remain confirmation-gated; do not weaken privacy or permission boundaries.

### 5. Reliability and performance
- Run the complete Robolectric suite and release lint.
- Add/refresh Compose screenshot coverage for the redesigned home and key island states.
- Check recomposition, animation and overlay lifecycle behavior.
- Build signed ARM64 and ARM32 APKs; do not publish a release until device testing is complete.

## Initial implementation
The first code change adds the shared home command center above the existing skin-specific home layouts. It is deliberately additive so the existing skin designs and action wiring remain available while the new experience is validated.

## Acceptance checklist
- [ ] Release build and Robolectric tests pass.
- [ ] Persian and English layouts render correctly.
- [ ] All skin variants retain their own visual identity.
- [ ] Voice, command, and studio actions invoke their existing callbacks.
- [ ] Large font scale and narrow screens remain usable.
- [ ] TalkBack announces assistant status without noisy repeated announcements.
- [ ] Dynamic Island interactions are regression-tested.
- [ ] ARM64 APK installs and core flows are tested on a physical device.
