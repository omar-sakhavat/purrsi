#!/usr/bin/env python3
"""
Fast Headless Android 14 (SDK 34) & Android 15 (SDK 35) Runtime Verification Runner.
Compiles main + unit-test Kotlin/Compose sources and boots DexApplication, MainActivity,
Jetpack Compose UI, and NotchOverlayService directly on Robolectric's real Android framework.
"""
import glob
import os
import subprocess
import sys
import zipfile

PROJECT_ROOT = "/home/user/dex-purrsi-notch"
APP_DIR = f"{PROJECT_ROOT}/app"
BUILD_DIR = f"{APP_DIR}/build"
CACHE_ROOT = "/home/user/.cache/android-build"
GRADLE_CACHE = f"{CACHE_ROOT}/gradle-home/caches"
AAR_OUT = f"{CACHE_ROOT}/aar-jars"
ROBO_JARS = f"{CACHE_ROOT}/robolectric-jars"
JDK = f"{CACHE_ROOT}/jdk17"
SDK = f"{CACHE_ROOT}/sdk"


def prepare_aar_and_robolectric_jars() -> None:
    os.makedirs(AAR_OUT, exist_ok=True)
    os.makedirs(ROBO_JARS, exist_ok=True)

    # Ensure Robolectric runtimeOnly JARs (Conscrypt + Native Graphics Runtime + SnakeYAML) exist
    extra_maven_jars = [
        ("conscrypt-openjdk-uber-2.5.2.jar", "https://repo1.maven.org/maven2/org/conscrypt/conscrypt-openjdk-uber/2.5.2/conscrypt-openjdk-uber-2.5.2.jar"),
        ("nativeruntime-dist-compat-1.0.16.jar", "https://repo1.maven.org/maven2/org/robolectric/nativeruntime-dist-compat/1.0.16/nativeruntime-dist-compat-1.0.16.jar"),
        ("snakeyaml-2.3.jar", "https://repo1.maven.org/maven2/org/yaml/snakeyaml/2.3/snakeyaml-2.3.jar"),
    ]
    for fname, url in extra_maven_jars:
        dest_jar = os.path.join(AAR_OUT, fname)
        if not os.path.exists(dest_jar):
            subprocess.run(["curl", "-fsSL", url, "-o", dest_jar], check=True)

    seen_aars = set()
    for aar in sorted(glob.glob(f"{GRADLE_CACHE}/modules-2/files-2.1/**/*.aar", recursive=True)):
        base = os.path.basename(aar)[:-4]
        if base in seen_aars:
            continue
        seen_aars.add(base)
        dest = os.path.join(AAR_OUT, f"{base}.jar")
        if not os.path.exists(dest):
            with zipfile.ZipFile(aar) as zf:
                if "classes.jar" in zf.namelist():
                    with open(dest, "wb") as f:
                        f.write(zf.read("classes.jar"))

    for rjar in glob.glob(f"{CACHE_ROOT}/m2-repo/**/android-all-instrumented-*.jar", recursive=True):
        link = os.path.join(ROBO_JARS, os.path.basename(rjar))
        if not os.path.exists(link):
            os.symlink(rjar, link)


def build_classpath() -> list[str]:
    cp = [
        f"{BUILD_DIR}/tmp/kotlin-classes/releaseUnitTest",
        f"{BUILD_DIR}/tmp/kotlin-classes/release",
        f"{BUILD_DIR}/intermediates/unit_test_config_directory/releaseUnitTest/generateReleaseUnitTestConfig/out",
        f"{BUILD_DIR}/intermediates/compile_and_runtime_not_namespaced_r_class_jar/release/processReleaseResources/R.jar",
        f"{BUILD_DIR}/intermediates/java_res/release/processReleaseJavaRes/out",
    ]
    cp.extend(sorted(glob.glob(f"{AAR_OUT}/*.jar")))

    seen_names = set()
    skip_tokens = (
        "-sources.jar", "-javadoc.jar", "listenablefuture-9999",
        "gradle-", "lint-", "aapt2-", "bundletool", "builder-", "r8-",
        "kotlin-stdlib-1.", "kotlin-reflect-1.", "kotlinx-coroutines-core-jvm-1.6",
    )
    for jar in sorted(glob.glob(f"{GRADLE_CACHE}/modules-2/files-2.1/**/*.jar", recursive=True)):
        base = os.path.basename(jar)
        if any(tok in base for tok in skip_tokens):
            continue
        if base not in seen_names:
            seen_names.add(base)
            cp.append(jar)

    cp.append(f"{SDK}/platforms/android-35/android.jar")
    return cp


def main() -> int:
    prepare_aar_and_robolectric_jars()
    cp = build_classpath()

    kc_cp = (
        glob.glob(f"{GRADLE_CACHE}/modules-2/files-2.1/org.jetbrains.kotlin/*/2.0.21/**/*.jar", recursive=True)
        + glob.glob(f"{GRADLE_CACHE}/modules-2/files-2.1/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.7.3/**/*.jar", recursive=True)
        + glob.glob(f"{GRADLE_CACHE}/modules-2/files-2.1/org.jetbrains.intellij.deps/**/*.jar", recursive=True)
        + glob.glob(f"{GRADLE_CACHE}/modules-2/files-2.1/org.jetbrains/annotations/23.0.0/**/*.jar", recursive=True)
    )
    kc_cp = [j for j in kc_cp if "-sources" not in j and "-javadoc" not in j]
    compose_plugin = glob.glob(
        f"{GRADLE_CACHE}/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-compose-compiler-plugin-embeddable/2.0.21/**/*.jar",
        recursive=True,
    )[0]

    env = os.environ.copy()
    env["JAVA_HOME"] = JDK

    os.makedirs(f"{BUILD_DIR}/tmp/kotlin-classes/release", exist_ok=True)
    os.makedirs(f"{BUILD_DIR}/tmp/kotlin-classes/releaseUnitTest", exist_ok=True)

    main_sources = sorted(glob.glob(f"{APP_DIR}/src/main/java/**/*.kt", recursive=True))
    test_sources = sorted(glob.glob(f"{APP_DIR}/src/test/java/**/*.kt", recursive=True))

    print("=== [1/3] Compiling Main Kotlin + Jetpack Compose Sources ===")
    subprocess.run(
        [
            f"{JDK}/bin/java", "-Xmx640m",
            "-cp", ":".join(kc_cp),
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
            "-no-stdlib", "-jvm-target", "17",
            f"-Xplugin={compose_plugin}",
            "-cp", ":".join(cp),
            "-d", f"{BUILD_DIR}/tmp/kotlin-classes/release",
        ] + main_sources,
        check=True,
        env=env,
    )

    print("=== [2/3] Compiling Robolectric Android Runtime Test Suite ===")
    subprocess.run(
        [
            f"{JDK}/bin/java", "-Xmx512m",
            "-cp", ":".join(kc_cp),
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
            "-no-stdlib", "-jvm-target", "17",
            f"-Xplugin={compose_plugin}",
            "-cp", ":".join(cp),
            "-d", f"{BUILD_DIR}/tmp/kotlin-classes/releaseUnitTest",
        ] + test_sources,
        check=True,
        env=env,
    )

    print("=== [3/3] Running Headless Android 14 (SDK 34) & Android 15 (SDK 35) Verification ===")
    has_cached_robo = bool(glob.glob(f"{ROBO_JARS}/android-all-instrumented-*.jar"))
    robo_flags = (
        ["-Drobolectric.offline=true", f"-Drobolectric.dependency.dir={ROBO_JARS}"]
        if has_cached_robo
        else []
    )
    res = subprocess.run(
        [
            f"{JDK}/bin/java",
            "-Xmx768m",
            "-XX:MaxMetaspaceSize=288m",
            "-XX:ReservedCodeCacheSize=64m",
            "-XX:+UseG1GC",
        ]
        + robo_flags
        + [
            "--add-opens=java.base/java.lang=ALL-UNNAMED",
            "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
            "--add-opens=java.base/java.io=ALL-UNNAMED",
            "--add-opens=java.base/java.net=ALL-UNNAMED",
            "--add-opens=java.base/java.util=ALL-UNNAMED",
            "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
            "-cp", ":".join(cp),
            "org.junit.runner.JUnitCore",
            "com.purrsi.AppBootAndOverlayVerificationTest",
        ],
        cwd=APP_DIR,
        env=env,
    )
    prepare_aar_and_robolectric_jars()
    return res.returncode


if __name__ == "__main__":
    sys.exit(main())
