# TERRA closed beta and release criteria

The baseline is the signed v0.5.17 release. Its tag and APK remain available. The app uses the same application ID and signing identity for in-place updates. Android generally blocks installing a lower version over a higher version, so the previous APK alone does not constitute a data-preserving rollback. A regression after an update calls for a forward fix signed with the same key. Export the profile before using a candidate.

The product priorities are map and camera fluidity, verified GPS, a short first run, and dependable Journal and Expedition data. Keep the two Design Kit themes, map-first layout and ten original marker assets. Compare Android captures with the Design Kit master and record areas where the basemap is limited by source data.

## Before a stable release

- Run the full JVM and Android suites. Inspect the Android visual captures for Vice City and Expedition in both light settings, including objective selection.
- Run the same-signer install and upgrade from v0.5.17 with the disposable Journey, GPS history, Journal, attachment, saved-location and settings fixture.
- Check install/update and recovery on a physical Android phone. Exercise export/import, corrupt archives, cancellation, low storage and interruption during restore. Confirm no loss in the original test profile.
- Record 30-minute walks under open sky and in dense streets, with the screen on and locked. Compare with a reference track and note provider gaps, false reveals and battery use.
- Measure startup and map performance with ordinary and enlarged histories, including memory after repeated activity recreation. Treat emulator timings as comparative observations.
- Run first-session tests with new users without explaining the interface. Check TalkBack, large text and readability outdoors. Follow the closed cohort for seven days before expanding it.

The signed-candidate workflow verifies APK installation and profile preservation using an Android emulator. It saves evidence and a signed APK for invited testing. Latest remains on the existing stable version until field results are recorded. After all gates pass, run the APK workflow on main with stable publication enabled and link the field review. Each stable version has an immutable APK asset.
