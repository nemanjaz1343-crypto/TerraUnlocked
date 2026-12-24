# Changelog

Starts with 0.5.52. For earlier versions see the GitHub Releases page.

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
