# Changelog

Starts with 0.5.52. For earlier versions see the GitHub Releases page.

## 0.5.62 (versionCode 191) - 2026-12-31

### Added
- The first walk: a new explorer is led from the first start to the first uncovered ground, with the distance and direction of the nearest hidden place. It can be closed at any time and steps aside for everything else.

### Changed
- Zooming out: walked ground stays visible the whole way instead of disappearing under the fog for a moment. Land and water of the wider map load earlier.
- The explanation of background GPS settings no longer interrupts the first walk. It comes with the next one.

### Fixed
- The first LOCATE after granting the location permission left the map on the whole world. It now flies down to you.

## 0.5.61 (versionCode 190) - 2026-12-29

### Added
- Leave a mark: hold a spot on the map and choose one of six signs (Worth it, Return, Table, Lookout, Hidden, Note). A name, a note and a photo are optional.
- Change photo: a visited place can get a nicer photo from the camera or the gallery, without going back. It stays visited and the earlier photo is kept.

### Changed
- Your own marks are fine instruments with a needle on the exact spot, by night and by day. Marks saved earlier are kept and get the new look.
- Moving a mark: it stands still and the map slides beneath it, with the distance from the old spot. Everything else is out of the way.
- A photo in the journal leads to the place on the map where it was taken. In an expedition each photo leads to its own place.
- The journal also lists visits whose place has its own light on the map.

### Fixed
- Cards at the bottom of the map no longer overlap the journal tab, the arrow button or each other.

## 0.5.60 (versionCode 189) - 2026-12-29

### Added
- Expeditions: say how much time you have and get a walk of two to six places nearby. Only the next place is known, the others are lights in the fog. Another walk is one tap away, and a place can be skipped.
- A finished expedition stays in the journal with its places, distance and photos, and opens on the map.

### Changed
- The day map has more contrast: warm ground, stronger greens, deeper water and grey buildings from dark to light with a few beige ones. From afar the ground is pale, and it turns darker as the buildings rise.
- By day places are small printed signs instead of lights, which could not be seen in sunlight.
- Choosing the stops yourself moved to Plan my own.

## 0.5.59 (versionCode 188) - 2026-12-29

### Added
- Towers, beaches, parks and places to eat have a card with a guardian. Before a visit it shows only a light in the fog; after the first visit with a photo the fog clears. Places you already visited show their guardian right away.

### Changed
- Tall buildings are called towers and invite you to look up.

### Fixed
- Fog is no longer drawn out into rays near the horizon when the map is tilted; it ends in an even haze.

## 0.5.58 (versionCode 187) - 2026-12-29

### Added
- Walk summary: when recording stops, the map shows your trail, the newly revealed area, the distance and the places you uncovered.

### Changed
- Unexplored ground lies under clouds, darker at night and lighter by day. Main roads and the coast show through faintly.
- Places and events stay hidden until you clear the fog around them. Saved places, the active objective, journeys and visited places are always shown. Search still finds every place by name. With the fog switched off everything is shown.
- Walking clears 60 m around you instead of 40 m, also along earlier walks.
- The fog is denser by default. An earlier, thinner setting is raised once; fog that was set to zero stays off.
- Places are quiet lights instead of diamond signs. A small symbol appears within 150 m or after a tap.
- A place opens with its name, one inviting sentence, the distance and one main button, in larger type. Everything else is behind More.
- Dotted footpaths are calmer.

### Fixed
- Lit windows and roofs no longer float where the map data hides a building.

## 0.5.57 (versionCode 186) - 2026-12-29

### Changed
- The map now has two looks: Vice City for the night and Day. They change by sunrise and sunset of the viewed place, or with the button and the sun/moon icon beside the TERRA logo. SETTINGS > DISPLAY > MODE can keep one of them on.
- Day is calmer and darker, so it does not glare.
- At night the main roads are softer and the sand is darker.
- Neighbouring buildings differ clearly in tone, and each wall keeps one even color.
- Hold the sun/moon icon to see sunrise and sunset times.

### Fixed
- Lit windows were visible only from very close up and not at all with MAP DETAIL on LIGHT. They now show as soon as buildings are drawn in 3D.

### Removed
- Golden Hour and Midnight lighting, the Expedition interface colors and the extra night palettes.

## 0.5.56 (versionCode 185) - 2026-12-29

### Changed
- Vice City Dusk and Midnight have new colors: deep blue ground, amber main roads as the brightest lines, dark blue-grey buildings and a narrow peach band on the horizon. Pink and purple stay only as small accents.
- Water fades more softly and further from the coast, in every map lighting.
- Buildings are less dark on the shaded side during the day.
- Ordinary towers no longer carry a marker from afar. It appears within 150 m of your position or when you tap the building. Landmarks, visited towers, the active objective and places in a journey keep theirs. Every tower can still be searched, opened and marked as visited, and nothing in your history changes.
- Landmark buildings are slightly brighter.

### Fixed
- The Burj Khalifa marker was about 900 m away from the tower.

### Added
- Lit windows on towers after sunset, seen from close up. SETTINGS > DISPLAY > LIT WINDOWS turns them off. They are a drawing and do not show who is at home.
- Burj Al Arab among the landmarks.

## 0.5.55 (versionCode 184) - 2026-12-29

### Added
- Map lighting: Golden Hour, Daylight, Vice City Dusk and Midnight, or AUTO by the local time of the viewed place. Works with every interface theme.
- Map detail setting: AUTO, LIGHT, BALANCED or FULL.
- Search for businesses, addresses, buildings, streets, regions, coordinates and categories, including "coffee near Burj Khalifa", spelling mistakes and names in other scripts.
- A place found by search opens on its own card. Closing it returns the camera to where you were. It is not added to your exploration unless you choose so.

### Changed
- Buildings have clearer sides and soft ground shadows, water is lighter along the coast, main roads are quieter and unexplored areas stand apart more clearly.
- Long camera flights rise above the map on the way.

## 0.5.54 (versionCode 183) - 2026-12-25

### Added
- Tapping a place from afar moves the camera in and opens its card. Closing the card returns to the previous position, zoom, rotation and tilt. Moving the map by hand keeps the view where you left it.

### Changed
- New map look for the Vice City theme: neutral buildings, deeper sea with a turquoise coast, warm sand, natural greens, calmer roads with a clearer hierarchy, and quiet accents for shops, food, nightlife and culture that follow the local time of day. The accents are drawn from map data and do not show real crowds. Expedition and the Marina Blue, Velvet Violet and Afterglow night styles keep their colors.
- Buildings are drawn at their mapped height at every zoom.
- Map Layers: Beach Access is now called Beaches. Beach data and place cards are unchanged.

### Removed
- Detailed towers for Dubai Marina, Building Height Scale and the Beach Access drawing in SETTINGS > DISPLAY.

## 0.5.53 (versionCode 182) - 2026-12-25

### Added
- Building Height Scale in SETTINGS > DISPLAY: keep AUTO, or show every building at 25-100% of its real height.
- Detailed towers for Dubai Marina (experimental, off by default): nine known towers with their own shapes, and a lighter version for distant views.

## 0.5.52 (versionCode 181) - 2026-12-25

Stabilization release: your data is safer. No visual changes apart from recovery and backup messages.

### Fixed
- Large backups (more than 600 files or 256 MB) can be restored, including ZIPs exported by older versions.
- An interrupted restore no longer locks the app. If automatic recovery fails, you can retry, save the recovery file or continue with the current data.
- Visited, active and planned places no longer disappear after browsing many other places. Places already lost are brought back when the map cache or a check-in photo note still describes them.
- Backups contain every visited place, including restaurants and hotel beaches.
- One damaged record no longer hides the whole journal, paths or saved places. The damaged original is kept aside.
- A visit recorded in the background is no longer overwritten when the journal is saved.

### Changed
- Every exported backup is read back and checked. Missing media files are reported.
- Discovered points are appended to their own file in the background instead of rewriting the whole history. Existing history is transferred once, on first start, and verified.

### Upgrade notes
- Install over the existing app. Do not uninstall it: that deletes all local data.
- Returning to 0.5.51 requires uninstalling, so export a backup before upgrading.
