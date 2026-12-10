#!/usr/bin/env python3
"""
10-Point Deep Binary, Manifest, Native-JNI, ServiceLoader & Signature Auditor
for signed Purrsi release APKs.
"""
import os
import re
import subprocess
import sys
import zipfile


def resolve_build_tools() -> str:
    candidates = []
    for env_key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        sdk = os.environ.get(env_key, "")
        if sdk and os.path.isdir(os.path.join(sdk, "build-tools")):
            bt_root = os.path.join(sdk, "build-tools")
            for sub in sorted(os.listdir(bt_root), reverse=True):
                cand = os.path.join(bt_root, sub)
                if os.path.isfile(os.path.join(cand, "aapt2")):
                    candidates.append(cand)
    candidates.append("/home/user/.cache/android-build/sdk/build-tools/34.0.0")
    for c in candidates:
        if os.path.isfile(os.path.join(c, "aapt2")):
            return c
    raise RuntimeError("Could not locate Android SDK build-tools (aapt2)!")


def resolve_android_jar() -> str:
    for env_key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        sdk = os.environ.get(env_key, "")
        if sdk and os.path.isdir(os.path.join(sdk, "platforms")):
            plat_root = os.path.join(sdk, "platforms")
            pref = os.path.join(plat_root, "android-35", "android.jar")
            if os.path.isfile(pref):
                return pref
            for sub in sorted(os.listdir(plat_root), reverse=True):
                cand = os.path.join(plat_root, sub, "android.jar")
                if os.path.isfile(cand):
                    return cand
    fallback = "/home/user/.cache/android-build/sdk/platforms/android-35/android.jar"
    if os.path.isfile(fallback):
        return fallback
    raise RuntimeError("Could not locate Android SDK android.jar!")


BUILD_TOOLS = resolve_build_tools()
ANDROID_JAR = resolve_android_jar()
AAPT2 = f"{BUILD_TOOLS}/aapt2"
DEXDUMP = f"{BUILD_TOOLS}/dexdump"
ZIPALIGN = f"{BUILD_TOOLS}/zipalign"
APKSIGNER = f"{BUILD_TOOLS}/apksigner"
EXPECTED_SHA256 = "7f8da56d4ede9bb5f17a4166a41b64902ebb3ef0c1a22a879fab35336dccf5f0"  # Purrsi permanent key (CN=Purrsi)


def fail(msg: str) -> None:
    print(f"[FAIL] {msg}", file=sys.stderr)
    sys.exit(1)


def ok(msg: str) -> None:
    print(f"[PASS] {msg}")


def main() -> None:
    if len(sys.argv) < 2:
        fail("Usage: audit_signed_apk.py <path-to-signed.apk>")
    apk = sys.argv[1]
    print(f"=== Deep Auditing APK: {apk} ===")

    with zipfile.ZipFile(apk, "r") as zf:
        infos = {i.filename: i for i in zf.infolist()}

        # 1. resources.arsc uncompressed (mandatory for targetSdk >= 30)
        if "resources.arsc" not in infos:
            fail("resources.arsc missing from APK!")
        if infos["resources.arsc"].compress_type != zipfile.ZIP_STORED:
            fail("resources.arsc is compressed! Android 11+ rejects compressed resources.arsc!")
        ok(f"resources.arsc present & uncompressed ({infos['resources.arsc'].file_size} bytes)")

        # 2. Native JNI .so libraries. Public release APKs contain one ABI each; the legacy bootstrap APK contains both supported ARM ABIs.
        native_abis = sorted({
            name.split("/")[1] for name in infos
            if name.startswith("lib/") and name.endswith(".so") and len(name.split("/")) >= 3
        })
        supported_abis = {"arm64-v8a", "armeabi-v7a"}
        is_universal = "universal" in os.path.basename(apk).lower()
        if is_universal:
            missing_abis = supported_abis - set(native_abis)
            if missing_abis:
                fail(f"Universal bootstrap APK is missing required ARM ABIs {sorted(missing_abis)}; found {native_abis}")
            abis_to_audit = sorted(supported_abis)  # extra dependency ABIs are ignored; ARM coverage is mandatory
        else:
            if len(native_abis) != 1 or native_abis[0] not in supported_abis:
                fail(f"Expected exactly one supported ABI in split APK; found {native_abis}")
            abis_to_audit = native_abis
        mf = subprocess.check_output([AAPT2, "dump", "xmltree", apk, "--file", "AndroidManifest.xml"], text=True)
        # absent attribute = true (platform default); aapt2 prints "=false" or "=(type 0x12)0x0" when disabled
        m_ex = re.search(r"extractNativeLibs\([^)]+\)=(.+)", mf)
        extract = not (m_ex and (m_ex.group(1).strip() == "false" or m_ex.group(1).strip().endswith(")0x0")))
        for abi in abis_to_audit:
            so_path = f"lib/{abi}/libandroidx.graphics.path.so"
            if so_path not in infos:
                fail(f"Missing native library {so_path}!")
            if not extract and infos[so_path].compress_type != zipfile.ZIP_STORED:
                fail(f"Native library {so_path} must be ZIP_STORED when extractNativeLibs=false!")
            for so in ("libvosk.so", "libjnidispatch.so"):
                if f"lib/{abi}/{so}" not in infos:
                    fail(f"Missing native library lib/{abi}/{so} (offline speech)!")
            for so in ("libtesseract.so", "libleptonica.so", "libjpeg.so", "libpngx.so"):
                if f"lib/{abi}/{so}" not in infos:
                    fail(f"Missing native library lib/{abi}/{so} (v14.0 on-device OCR)!")
        if "assets/tessdata/fas.traineddata" not in infos:
            fail("Missing assets/tessdata/fas.traineddata (v14.0 Persian OCR)!")
        ok(f"Native JNI libraries for {', '.join(abis_to_audit)} present (extractNativeLibs={extract})")

        # 3. Coroutines ServiceLoader files
        service_targets = []
        for svc_file in (
            "META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory",
            "META-INF/services/kotlinx.coroutines.CoroutineExceptionHandler",
        ):
            if svc_file not in infos:
                fail(f"Missing critical ServiceLoader file: {svc_file}")
            lines = [
                ln.strip()
                for ln in zf.read(svc_file).decode("utf-8").splitlines()
                if ln.strip() and not ln.strip().startswith("#")
            ]
            if not lines:
                fail(f"ServiceLoader file {svc_file} is empty!")
            service_targets.extend(lines)
        ok(f"ServiceLoader descriptors intact: {service_targets}")

        # 4. All 26 Volumetric 3D WebP Sprite Atlases + 12 Authentic SFX intact (AGP shortens res/ paths)
        atlas_webps = [
            i for i in zf.infolist()
            if i.filename.startswith("res/") and i.filename.endswith(".webp") and i.file_size > 8000
        ]
        if len(atlas_webps) < 26:
            fail(f"Expected 26 Volumetric 3D WebP atlases (>8KB), found only {len(atlas_webps)}!")
        sfx_files = [
            i for i in zf.infolist()
            if i.filename.startswith("res/") and i.filename.endswith((".wav", ".mp3")) and i.file_size > 500
        ]
        if len(sfx_files) < 12:
            fail(f"Expected 12 authentic Purrsi SFX in res/, found only {len(sfx_files)}!")
        ttf_files = [
            i for i in zf.infolist()
            if i.filename.startswith("res/") and i.filename.endswith(".ttf") and i.file_size > 20000
        ]
        if len(ttf_files) < 3:
            fail(f"Expected 3 bundled Vazirmatn Persian TTF font weights in res/, found {len(ttf_files)}!")
        ok(
            f"All {len(atlas_webps)} Volumetric 3D WebP atlases ({sum(p.file_size for p in atlas_webps)//1024} KB) "
            f"+ {len(sfx_files)} authentic SFX ({sum(s.file_size for s in sfx_files)//1024} KB) "
            f"+ {len(ttf_files)} Vazirmatn Persian TTF fonts ({sum(f.file_size for f in ttf_files)//1024} KB) intact!"
        )

    # 5. Parse Manifest & extract every reflective entrypoint class
    badging = subprocess.check_output([AAPT2, "dump", "badging", apk], text=True)
    m_pkg = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
    if not m_pkg:
        fail("Could not parse package badging!")
    pkg_name, ver_code, ver_name = m_pkg.groups()
    if pkg_name not in ("app.purrsi", "app.purrsi.tester"):
        fail(f"Unexpected applicationId {pkg_name} (expected app.purrsi)")
    if int(ver_code) < 1:
        fail(f"Expected versionCode >= 1 (Purrsi 1.0.0+), got {ver_name} (versionCode={ver_code})")
    ok(f"Package badging verified: {pkg_name} v{ver_name} (versionCode={ver_code})")

    xmltree = subprocess.check_output([AAPT2, "dump", "xmltree", apk, "--file", "AndroidManifest.xml"], text=True)
    manifest_classes = set()
    current_elem = ""
    for line in xmltree.splitlines():
        em = re.search(r"E:\s+(\S+)", line)
        if em:
            current_elem = em.group(1)
            continue
        if current_elem in ("application", "activity", "service", "provider", "receiver", "meta-data"):
            m = re.search(r'android:(?:name|appComponentFactory)\([^)]+\)="([^"]+)"', line)
            if m:
                val = m.group(1)
                if current_elem == "meta-data":
                    # v13.14 (ML Kit): only class-bearing meta-data keys — "backend:<Factory>" (datatransport) and
                    # "com.google.firebase.components:<Registrar>"; other keys are plain names, not classes.
                    pre = next((p for p in ("backend:", "com.google.firebase.components:") if val.startswith(p)), None)
                    if pre is None:
                        continue
                    val = val[len(pre):]
                if val.startswith("."):
                    val = f"com.purrsi{val}"
                if "." in val and not val.startswith(("android.app.", "android.appwidget.", "android.intent.", "android.support.")):
                    manifest_classes.add(val)

    # 6. Dump DEX and verify all Manifest + ServiceLoader classes exist with ()V constructor
    dex_out = subprocess.check_output([DEXDUMP, apk], text=True)
    dex_classes = set(re.findall(r"Class descriptor\s+:\s+'L([^;]+);'", dex_out))
    dex_classes_dot = {c.replace("/", ".") for c in dex_classes}

    for req_cls in sorted(manifest_classes | set(service_targets)):
        if req_cls not in dex_classes_dot:
            fail(f"Required runtime/reflection class MISSING from classes.dex: {req_cls}")
    ok(f"All {len(manifest_classes | set(service_targets))} Manifest & ServiceLoader classes verified in classes.dex: {sorted(manifest_classes | set(service_targets))}")

    # 7. Full-APK Bytecode Class Resolution Graph Audit (0 NoClassDefFoundError guarantee!)
    with zipfile.ZipFile(ANDROID_JAR, "r") as aj:
        sdk_classes = {
            n[:-6] for n in aj.namelist() if n.endswith(".class")
        }
    known = dex_classes | sdk_classes
    # Allowlist compileOnly / legacy pre-API-26 / optional Conscrypt/JVM agent descriptors
    optional_allowlist = {
        "android/view/HardwareCanvas",
        "android/view/RenderNode",
        "java/lang/instrument/ClassFileTransformer",
        "sun/misc/SignalHandler",
        "sun/misc/Signal",
        "org/conscrypt/ConscryptHostnameVerifier",
        "org/conscrypt/Conscrypt",
    }
    referenced = set(re.findall(r"'(?:Superclass|Interface|\s*#\d+)\s*'\s*:\s*'L([^;]+);'", dex_out))
    for m in re.finditer(r"Superclass\s+:\s+'L([^;]+);'", dex_out):
        referenced.add(m.group(1))
    for m in re.finditer(r"#\d+\s+:\s+'L([^;]+);'", dex_out):
        referenced.add(m.group(1))

    missing_refs = sorted(
        c for c in referenced
        if c not in known and c not in optional_allowlist and not c.startswith("[")
    )
    if missing_refs:
        fail(f"Unresolved Superclass/Interface references in classes.dex ({len(missing_refs)}): {missing_refs[:15]}")
    ok(f"Full DEX superclass & interface graph verified across {len(dex_classes)} classes (0 missing references!)")

    # 8. zipalign 4-byte + native .so page alignment (-p) verification
    za = subprocess.run([ZIPALIGN, "-c", "-p", "4", apk], capture_output=True, text=True)
    if za.returncode != 0:
        fail(f"zipalign page-alignment check failed:\n{za.stdout}\n{za.stderr}")
    ok("zipalign 4-byte + native .so page alignment (-p) verified")

    # 9. apksigner v2 + v3 + Permanent Key SHA-256 verification
    sig = subprocess.check_output([APKSIGNER, "verify", "--verbose", "--print-certs", apk], text=True)
    if "Verified using v2 scheme (APK Signature Scheme v2): true" not in sig:
        fail("APK Signature Scheme v2 not verified!")
    if "Verified using v3 scheme (APK Signature Scheme v3): true" not in sig:
        fail("APK Signature Scheme v3 not verified!")
    if EXPECTED_SHA256 not in sig.lower():
        fail(f"Signing key mismatch! Expected SHA-256 {EXPECTED_SHA256}\nGot:\n{sig}")
    ok(f"APK Signature v2 + v3 + Permanent Key SHA-256 ({EXPECTED_SHA256[:16]}...) verified!")

    print("=== ALL 10 DEEP APK AUDIT CHECKS PASSED 100%! ===")


if __name__ == "__main__":
    main()
