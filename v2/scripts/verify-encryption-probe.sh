#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}
export ANDROID_HOME="$sdk"
sdk_tools="$sdk/build-tools/35.0.0"
adb="$sdk/platform-tools/adb"
test_apk="data/build/outputs/apk/androidTest/debug/data-debug-androidTest.apk"
app_apk="app/build/outputs/apk/debug/app-debug.apk"
probe=()
if [[ -n "${PROBE_SQLCIPHER_VERSION:-}" ]]; then probe+=("-PprobeSqlCipherVersion=$PROBE_SQLCIPHER_VERSION"); fi
if [[ -n "${PROBE_SQLITE_VERSION:-}" ]]; then probe+=("-PprobeSqliteVersion=$PROBE_SQLITE_VERSION"); fi
if [[ "${PROBE_DRIVER:-false}" == true ]]; then probe+=("-Pandroid.testInstrumentationRunnerArguments.probeDriver=true"); fi

if (( $# > 1 )) || [[ ${1:-} != "" && ${1:-} != --device-only ]]; then
    printf 'Usage: %s [--device-only]\n' "$0" >&2
    exit 2
fi

verify_host() {
    ./gradlew --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process "${probe[@]}" \
        :domain:clean :data:clean :app:clean
    ./gradlew --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process "${probe[@]}" \
        :domain:jvmTest :data:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
    ./gradlew --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process "${probe[@]}" \
        :data:assembleDebugAndroidTest
    ./gradlew "${probe[@]}" :data:dependencyInsight --configuration debugAndroidTestRuntimeClasspath --dependency androidx.sqlite
    ./gradlew "${probe[@]}" :data:dependencyInsight --configuration debugAndroidTestRuntimeClasspath --dependency sqlcipher-android

    "$sdk_tools/apksigner" verify --print-certs "$app_apk"
    "$sdk_tools/zipalign" -c -P 16 4 "$app_apk"
    app_members=$(unzip -Z1 "$app_apk")
    if grep -q 'libsqlcipher.so' <<< "$app_members"; then
        printf '%s\n' 'SQLCipher must only be in the isolated test APK' >&2
        exit 1
    fi
    "$sdk_tools/zipalign" -c -P 16 4 "$test_apk"
    native=$(mktemp -d)
    trap 'rm -rf -- "$native"' EXIT
    unzip -q "$test_apk" 'lib/arm64-v8a/*.so' -d "$native"
    readelf_bin=${READELF:-readelf}
    test -f "$native/lib/arm64-v8a/libsqlcipher.so"
    for library in "$native"/lib/arm64-v8a/*.so; do
        printf '%s\n' "$(basename -- "$library")"
        "$readelf_bin" -lW "$library" | while read -r type offset virt phys file mem flags; do
            if [[ "$type" == LOAD ]]; then
                alignment=${flags##* }
                if (( alignment < 0x4000 )); then
                    printf '%s\n' "16 KB ELF segment alignment failed for $library" >&2
                    exit 1
                fi
            fi
        done
    done
}

if [[ ${1:-} != --device-only ]]; then
    verify_host
fi

if ! "$adb" get-state >/dev/null; then
    printf '%s\n' 'Android probe pending. Connect one device or start an emulator, authorize ADB if prompted, then run ./scripts/verify-encryption-probe.sh --device-only.' >&2
    exit 1
fi

abi=$("$adb" shell getprop ro.product.cpu.abi | tr -d '\r')
page_size=$("$adb" shell getconf PAGE_SIZE | tr -d '\r')
printf 'Device ABI %s, page size %s\n' "$abi" "$page_size"
if [[ "$abi" != "${PROBE_ABI:-arm64-v8a}" || "$page_size" != "${PROBE_PAGE_SIZE:-16384}" ]]; then
    printf '%s\n' 'Device does not match the requested ABI and page-size evidence profile.' >&2
    exit 1
fi
./gradlew --no-daemon "${probe[@]}" :data:connectedDebugAndroidTest
