#!/usr/bin/env python3
"""Read the actual merged Android release manifest, never a source-only manifest."""
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID = '{http://schemas.android.com/apk/res/android}'

def verify(path):
    root = ET.parse(path).getroot()
    assert root.get('package') == 'com.terraunlocked', 'Package identity changed'
    perms = {e.get(ANDROID+'name') for e in root if e.tag.startswith('uses-permission')}
    assert 'android.permission.REQUEST_INSTALL_PACKAGES' not in perms, 'Play artifact asks for package installation'
    sdk = root.find('uses-sdk')
    assert sdk is not None and int(sdk.get(ANDROID+'targetSdkVersion', '0')) >= 36, 'Play target API is too low'
    app = root.find('application')
    assert app is not None and app.get(ANDROID+'allowBackup') == 'false', 'Automatic backup is not disabled'
    assert app.get(ANDROID+'usesCleartextTraffic') == 'false', 'Cleartext traffic is not disabled'
    print(f'PASS: Play merged manifest {path}')

if __name__ == '__main__':
    if len(sys.argv) != 2:
        raise SystemExit('usage: verify_play_manifest.py MERGED_MANIFEST.xml')
    verify(Path(sys.argv[1]))
