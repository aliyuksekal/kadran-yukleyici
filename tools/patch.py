#!/usr/bin/env python3
"""Gadgetbridge kaynağını Kadran Yükleyici'ye çevirir.

Kullanım: python3 tools/patch.py <gadgetbridge-klasörü>
overlay/ klasörü önceden kopyalanmış olmalı.
"""
import os
import re
import sys

root = sys.argv[1]
version_name = os.environ.get("KADRAN_VERSION_NAME", "1.0.0")
version_code = os.environ.get("KADRAN_VERSION_CODE", "1")


def edit(path, fn):
    full = os.path.join(root, path)
    with open(full, encoding="utf-8") as f:
        before = f.read()
    after = fn(before)
    if after == before:
        sys.exit(f"patch.py: {path} değişmedi, Gadgetbridge kaynağı beklenenden farklı")
    with open(full, "w", encoding="utf-8") as f:
        f.write(after)


def must_sub(pattern, repl, text, count=1, flags=0):
    new, n = re.subn(pattern, repl, text, count=count, flags=flags)
    if n == 0:
        sys.exit(f"patch.py: bulunamadı: {pattern}")
    return new


def gradle(s):
    s = must_sub(r'applicationId = "nodomain\.freeyourgadget\.gadgetbridge"', 'applicationId = "com.matali.kadran"', s)
    s = must_sub(r'versionName = "[^"]*"', f'versionName = "{version_name}"', s)
    s = must_sub(r"versionCode = \d+", f"versionCode = {version_code}", s)
    s = must_sub(r"minSdk = \d+", "minSdk = 26", s)
    s = must_sub(r"lint \{", "lint {\n        checkReleaseBuilds = false", s)
    s = must_sub(
        r'getByName\("release"\) \{',
        'getByName("release") {\n'
        '            if (nightlyStoreFile.isPresent) signingConfig = signingConfigs.getByName("nightly")',
        s,
    )
    return s


def manifest(s):
    # Başlatıcı artık bizim ekranımız
    s = must_sub(
        r'(<activity\s+android:name="\.activities\.ControlCenterv2".*?<intent-filter>.*?)'
        r'\s*<category android:name="android\.intent\.category\.LAUNCHER" />',
        r"\1",
        s,
        flags=re.S,
    )
    ours = """
        <activity
            android:name="com.matali.kadran.KadranActivity"
            android:exported="true"
            android:label="@string/kadran_app_name"
            android:launchMode="singleTop">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        <activity
            android:name="com.matali.kadran.KadranIntroActivity"
            android:exported="false" />
        <activity
            android:name="com.matali.kadran.KadranEditorActivity"
            android:exported="false"
            android:label="@string/kadran_editor_title"
            android:parentActivityName="com.matali.kadran.KadranActivity"
            android:windowSoftInputMode="adjustResize" />
        <activity
            android:name="com.matali.kadran.studio.StudioActivity"
            android:exported="false"
            android:label="@string/studio_title"
            android:parentActivityName="com.matali.kadran.KadranActivity"
            android:windowSoftInputMode="adjustResize" />
        <activity
            android:name="com.matali.kadran.studio.CropActivity"
            android:exported="false"
            android:label="@string/kadran_crop_title" />
"""
    s = must_sub(r'(<activity\s+android:name="\.activities\.ControlCenterv2")', ours + r"        \1", s)
    return s


edit("app/build.gradle.kts", gradle)
edit("app/src/main/AndroidManifest.xml", manifest)
print("patch.py: tamam", version_name, version_code)
