# TerraUnlocked 0.4.83 — Compass regression, cross-country Missions and ROUTE default

A focused correction to 0.4.82. Data persistence schemas and existing verified GPS/discovery history are unchanged.

## Compass (responsiveness)

Root cause: the 0.4.82 heading-up frame loop called osmdroid's `setMapOrientation` on nearly every UI frame while turning. That operation redraws map tiles, fog and all markers, causing much worse stutter on slower phones.

Correction:
- Remove the frame-driven 60-FPS map orientation loop.
- Sensor changes alone schedule a map angle update when >=120ms have elapsed and the heading differs by >=4°; ease toward target with shortest-turn interpolation, no full 360° spins.
- Pre-filter distant objectives before projecting/drawing during a rotation.
- Preserve optional heading-up mode and automatic north-up reset.

This deliberately reduces the number of expensive full-map rotations. On-device FPS and perceived motion still require field validation; it is not possible to guarantee smoothness by static analysis.

## Missions and worldwide objectives

Root causes:
- At world zoom 0.4.82 showed only the old 13 site core despite adding a broader 65+ catalog.
- New country objective queries began only at zoom 7.5; at zoom 8 only the most important (usually Wikidata) sights survived tier filtering.
- The Missions popup always included Dubai objectives and did not refresh when new regional OSM cells arrived. Users outside Dubai could see irrelevant Dubai results and believe local objectives were missing.

Correction:
- Display the entire bundled world seed catalog (including 25 more cross-country points, e.g. Belgrade, Novi Sad, Amsterdam and Vienna) even when zoomed far out.
- Start strictly bounded OSM location fetches at zoom 7 and show more locally tagged attraction categories earlier, without querying whole countries.
- Add a single shared zoom-aware distance radius for both displayed OSM markers and the Missions listing.
- Missions list now defaults to objectives around the *map's current center*, plus the user's active Journey / active objective, instead of the Dubai catalog. Search can still find known global names.
- Include a manual 'REFRESH PLACES NEAR MAP CENTER' action and an empty/loading/offline explanation.
- Keep a lightweight callback so the open Missions popup refreshes automatically when the next OSM cell is cached.

Limitations: World seeds are intentionally not exhaustive, Overpass requests have timeouts and throttling. Some cities still require a data connection and several seconds before POIs appear; the UI now explains that status rather than silently presenting a blank list.

## ROUTE

- Route line is OFF by default on fresh installs and for existing installs without an explicit choice.
- If the user turns ROUTE ON/OFF, the choice is persisted independently and survives restarts.
- The underlying GPS route and revealed map data are never deleted or modified by this setting.

## Regression checks

GitHub CI unit + build must pass. Manually test on device:
1. Rotate compass slowly/quickly 360° with fog and objectives enabled for 5 min, monitor FPS and input response; switch heading mode twice.
2. Pan to Serbia, Netherlands, England, Turkey and a country not in seed catalog; zoom at 4, 7, 9, 13, 16. Verify seeded landmarks visible, local OSM places fetched, and Missions list updates without re-opening.
3. Remove data connection before panning, then restore it and use REFRESH.
4. Open Missions in Dubai and in other countries; verify Dubai places do not obscure local results.
5. On an old install with no route preference, restart and confirm ROUTE OFF. Turn it ON, restart and confirm ON, toggle OFF, restart and confirm OFF.
6. Regression: verify Journey, manual reveal/Undo, GPS tracking and backup/export unchanged.
