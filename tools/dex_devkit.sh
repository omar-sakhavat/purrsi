#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# Purrsi Self-Bootstrapping Android DevKit & Verification Pipeline
# Usage:
#   ./tools/dex_devkit.sh test    -> Headless Android 14 & 15 Runtime Tests
#   ./tools/dex_devkit.sh build   -> Official Gradle Release APK + R8 + Signing
#   ./tools/dex_devkit.sh audit   -> 10-Point Binary/DEX/JNI/Signature Audit
#   ./tools/dex_devkit.sh all     -> Full Build + Runtime Test + Deep APK Audit
# ==============================================================================

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
CACHE_ROOT="/home/user/.cache/android-build"

bootstrap_if_needed() {
    mkdir -p "$CACHE_ROOT"
    if [ ! -x "$CACHE_ROOT/jdk17/bin/java" ]; then
        echo "[Bootstrap] Downloading Eclipse Temurin JDK 17..."
        mkdir -p "$CACHE_ROOT/jdk17"
        curl -fsSL "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse" \
            | tar -xz -C "$CACHE_ROOT/jdk17" --strip-components=1
    fi

    if [ ! -f "$CACHE_ROOT/sdk/platforms/android-35/android.jar" ]; then
        echo "[Bootstrap] Downloading Android Command-Line Tools & SDK 35..."
        if [ ! -x "$CACHE_ROOT/sdk/cmdline-tools/latest/bin/sdkmanager" ]; then
            mkdir -p "$CACHE_ROOT/sdk/cmdline-tools"
            curl -fsSL "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip" -o "$CACHE_ROOT/cmdtools.zip"
            unzip -q -o "$CACHE_ROOT/cmdtools.zip" -d "$CACHE_ROOT/sdk/cmdline-tools"
            rm -rf "$CACHE_ROOT/sdk/cmdline-tools/latest"
            mv "$CACHE_ROOT/sdk/cmdline-tools/cmdline-tools" "$CACHE_ROOT/sdk/cmdline-tools/latest"
            rm -f "$CACHE_ROOT/cmdtools.zip"
        fi
        (yes || true) | JAVA_HOME="$CACHE_ROOT/jdk17" "$CACHE_ROOT/sdk/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$CACHE_ROOT/sdk" \
            "platform-tools" "platforms;android-36" "build-tools;34.0.0" >/dev/null
    fi

    if [ ! -L /home/user/.m2 ]; then
        mkdir -p "$CACHE_ROOT/m2-repo"
        rm -rf /home/user/.m2
        ln -s "$CACHE_ROOT/m2-repo" /home/user/.m2
    fi
}

bootstrap_if_needed

export JAVA_HOME="$CACHE_ROOT/jdk17"
export ANDROID_HOME="$CACHE_ROOT/sdk"
export ANDROID_SDK_ROOT="$CACHE_ROOT/sdk"
export GRADLE_USER_HOME="$CACHE_ROOT/gradle-home"
export GRADLE_OPTS="-Xmx64m -XX:MaxMetaspaceSize=96m -XX:ReservedCodeCacheSize=32m -XX:+UseSerialGC"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/34.0.0:$PATH"

MODE="${1:-all}"
APK_OUT="$PROJECT_DIR/app/build/outputs/apk/release/app-release.apk"

case "$MODE" in
    test)
        cd "$PROJECT_DIR"
        ./gradlew generateReleaseUnitTestConfig compileReleaseUnitTestKotlin --stacktrace
        python3 "$SCRIPT_DIR/run_android_runtime_tests.py"
        ;;
    build)
        cd "$PROJECT_DIR"
        ./gradlew assembleRelease --stacktrace
        ;;
    audit)
        TARGET="${2:-$APK_OUT}"
        python3 "$SCRIPT_DIR/audit_signed_apk.py" "$TARGET"
        ;;
    all)
        cd "$PROJECT_DIR"
        ./gradlew assembleRelease --stacktrace
        ./gradlew generateReleaseUnitTestConfig compileReleaseUnitTestKotlin --stacktrace
        python3 "$SCRIPT_DIR/run_android_runtime_tests.py"
        python3 "$SCRIPT_DIR/audit_signed_apk.py" "$APK_OUT"
        ;;
    *)
        echo "Usage: $0 {test|build|audit|all}"
        exit 1
        ;;
esac
