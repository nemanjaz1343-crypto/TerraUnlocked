# Private Android test channel (0.5.43)

No new public release is created. Do not enable the public cloud manifest. The private
preview is deliberately a draft view, not a verified or publicly licensed catalog.

Build with `-PterraPrivateTest=true :app:assembleRelease`, using the existing
permanent Android signing key. The private workflow checks unit tests, the existing
0.5.42 signing certificate, package name and increasing versionCode; only encrypted
APK bytes leave CI. Generate a new recipient certificate for every private delivery.
Do not upload a plaintext APK to the public repository.

The first private update is manually installed over the existing signed app (do not
uninstall it). Settings → Data → Experience Packs / Private Preview: sign in with
the existing TERRA Studio credentials. Password is not persisted by TERRA, and the
session is held in memory. Re-authenticate after process restart or expiry. Sign out
clears the local preview cache. Catalog data is read from authenticated, security
invoker SQL preview views; archived and unsourced destinations are excluded and only
required experience objectives count as required targets. The public manifest is
unchanged and disabled. This is a preview; access and entry points remain unverified.

Check for Updates uses a read-only admin-authorized record in
`public.terra_private_updates`. It opens the new private Library file in a browser
for owner download and Android installation. Never insert an update record before
the signed APK has passed verification and has been saved to the owner's Library.
The app only accepts Library file IDs, not arbitrary URLs. No background distribution
or installation occurs. The user must be signed into ChatGPT to retrieve the file.
