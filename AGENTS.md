# TERRA Android releases

When delivering a new app version, including a version requested for testing, finish by making it available through DATA → CHECK FOR UPDATES unless the user explicitly requests a private or artifact-only build.

- Check that the release workflow targets the new version and the correct previous release. Preserve signing identity and run the regression, clean-install and in-place upgrade checks. Stop publication if required checks fail.
- Publish the verified signed APK as the latest public GitHub Release. An Actions artifact alone is insufficient for the in-app updater. Never overwrite a released APK.
- Verify that /releases/latest lists the intended tag and that its downloadable APK matches the verified build. Report the link and distinguish automated checks from physical device testing.
