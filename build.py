#!/usr/bin/env python3
"""Builds dist/<plugin id>.mtp.

Needs: JDK 17+, Python 3, Android SDK (android.jar + build-tools with d8).
GitHub's ubuntu runners already have all three, so the workflow just runs
`python3 build.py`.

An .mtp is a zip: manifest.json + classes.dex + icon.png. The MargyPlugin base
class is supplied by margy t at run time, so it is compiled against a tiny
stub below and is NOT put into the dex.
"""
import glob
import json
import os
import shutil
import subprocess
import sys
import zipfile

ROOT = os.path.dirname(os.path.abspath(__file__))
BUILD = os.path.join(ROOT, "build")
DIST = os.path.join(ROOT, "dist")

API_STUB = """package cat.narezany.margyt.plugin;

import android.app.Activity;
import android.content.Context;

public abstract class MargyPlugin {
    public void onStart(Context c) {}
    public void onActivityCreated(Activity a) {}
    public void onActivityResumed(Activity a) {}
    public void onActivityPaused(Activity a) {}
    public int onColour(int c) { return c; }
    public String onRegion(String key, String value) { return value; }
    public void onStop() {}
}
"""


def run(cmd):
    print("+", " ".join(cmd), flush=True)
    r = subprocess.run(cmd)
    if r.returncode != 0:
        sys.exit("FAILED: " + " ".join(cmd))


def sdk_root():
    for var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        p = os.environ.get(var)
        if p and os.path.isdir(p):
            return p
    for p in ("/usr/local/lib/android/sdk", os.path.expanduser("~/Android/Sdk")):
        if os.path.isdir(p):
            return p
    sys.exit("Android SDK not found (set ANDROID_HOME)")


def pick_android_jar(sdk):
    jars = glob.glob(os.path.join(sdk, "platforms", "android-*", "android.jar"))
    if not jars:
        sys.exit("no android.jar in " + sdk)

    def level(p):
        name = os.path.basename(os.path.dirname(p)).replace("android-", "")
        digits = "".join(ch for ch in name if ch.isdigit())
        return int(digits) if digits else 0

    wanted = [j for j in jars if level(j) == 34]
    return wanted[0] if wanted else sorted(jars, key=level)[-1]


def pick_d8(sdk):
    found = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "d8")))
    if not found:
        sys.exit("no d8 in " + sdk + "/build-tools")
    return found[-1]


def main():
    sdk = sdk_root()
    android_jar = pick_android_jar(sdk)
    d8 = pick_d8(sdk)
    print("android.jar:", android_jar)
    print("d8:", d8)

    shutil.rmtree(BUILD, ignore_errors=True)
    shutil.rmtree(DIST, ignore_errors=True)
    api_src = os.path.join(BUILD, "api_src")
    api_out = os.path.join(BUILD, "api")
    classes = os.path.join(BUILD, "classes")
    dex_out = os.path.join(BUILD, "dex")
    for d in (os.path.join(api_src, "cat", "narezany", "margyt", "plugin"), api_out, classes, dex_out, DIST):
        os.makedirs(d, exist_ok=True)

    stub = os.path.join(api_src, "cat", "narezany", "margyt", "plugin", "MargyPlugin.java")
    with open(stub, "w", encoding="utf-8") as f:
        f.write(API_STUB)

    javac = ["javac", "-nowarn", "-source", "8", "-target", "8", "-Xlint:-options",
             "-encoding", "UTF-8", "-bootclasspath", android_jar]
    run(javac + ["-d", api_out, stub])

    sources = glob.glob(os.path.join(ROOT, "*.java"))
    if not sources:
        sys.exit("no .java files next to build.py")
    run(javac + ["-classpath", api_out, "-d", classes] + sources)

    class_files = glob.glob(os.path.join(classes, "**", "*.class"), recursive=True)
    run([d8, "--release", "--min-api", "21", "--lib", android_jar,
         "--classpath", api_out, "--output", dex_out] + class_files)

    with open(os.path.join(ROOT, "manifest.json"), encoding="utf-8") as f:
        manifest = json.load(f)
    out = os.path.join(DIST, manifest["id"] + ".mtp")
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        z.write(os.path.join(ROOT, "manifest.json"), "manifest.json")
        z.write(os.path.join(dex_out, "classes.dex"), "classes.dex")
        icon = os.path.join(ROOT, "icon.png")
        if os.path.exists(icon):
            z.write(icon, "icon.png")
    print("built", out, os.path.getsize(out), "bytes")


if __name__ == "__main__":
    main()
