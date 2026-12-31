# Minumal pool (V4)

Minimalistic 2D Android pool game with 3D-spin billiards physics, deterministic probabilistic AI, move-rating analysis, pause menu, end-of-game statistics, and consistent-key GitHub Auto-Updates.

## What's New in V4
- **Fixed & Deterministic Rating System**: Fixed the outcome-reset bug that misclassified clean pots as blunders and scratches as good moves. Both live gameplay and AI simulation now run on an identical fixed timestep (`1/60s`, 16 substeps) with angle-jitter robustness checks so suggested moves always pocket cleanly and are strictly better than the player's shot.
- **Pause Menu**: Replaced the top-right `RACK` button with `PAUSE` (opens a modal with **BACK TO MENU** and **RACK**). `PAUSE` is automatically dimmed and disabled while rewatching a suggested move.
- **End-of-Game Statistics & Move Rankings**: Clearing all object balls opens a scrollable summary screen showing total shots, pots, scratches, overall accuracy %, rating breakdown, and every player move ranked in order.
