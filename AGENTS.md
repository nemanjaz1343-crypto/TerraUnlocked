# TERRA Android releases

## Publishing requires explicit owner approval

Never publish automatically. Finishing a feature, fix or test version ends with a local build and a report, not a release. Each of the following needs the owner's explicit approval in the current conversation, for that specific action and version:

- pushing any branch or tag, or changing remote branches in any other way;
- opening or merging a pull request;
- starting or re-running a GitHub Actions workflow;
- creating, editing or deleting a GitHub Release.

Approval for one version or action does not carry over to the next. Do not bypass the local guards (disabled push URL, `pre-push` hook) without that approval. Never print, copy or commit signing keys, passwords or tokens. Keep the package `com.terraunlocked` and the existing signing certificate. See `docs/LOCAL_DEVELOPMENT.md`.

Development happens on the local branch `dev/next`, based on `v0.5.51` (`8f767f6`). `main` is outdated and is not a baseline.

## Release checklist (only after approval)

When the owner has approved publishing a version, make it available through DATA → CHECK FOR UPDATES.

- Check that the release workflow targets the new version and the correct previous release. Preserve signing identity, run unit tests, and verify APK version and signature. Run emulator tests only when the user explicitly requests them. For routine changes, optimize the implementation and publish the signed update for manual testing on the user's phone. Avoid duplicate signed builds by using a feature branch outside the signed push trigger for pull requests. Stop publication if required checks fail.
- Publish the verified signed APK as the latest public GitHub Release. An Actions artifact alone is insufficient for the in-app updater. Never overwrite a released APK.
- Verify that /releases/latest lists the intended tag and that its downloadable APK matches the verified build. Report the link and distinguish automated checks from physical device testing.
