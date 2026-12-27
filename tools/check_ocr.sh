#!/bin/sh
# Check the final DEX, since debug tests run before shrinking and cannot catch this.
set -eu
apk=${1:-downloads/PitStop.apk}
if command -v apkanalyzer >/dev/null 2>&1; then
    analyzer=apkanalyzer
else
    analyzer="${ANDROID_HOME:?Set ANDROID_HOME or add apkanalyzer to PATH}/cmdline-tools/latest/bin/apkanalyzer"
fi
if [ ! -f "$apk" ]; then
    echo "Missing APK $apk" >&2
    exit 1
fi

manifest=$("$analyzer" manifest print "$apk")
status=0
for cls in \
    com.google.mlkit.common.internal.CommonComponentRegistrar \
    com.google.mlkit.vision.common.internal.VisionCommonRegistrar \
    com.google.mlkit.vision.text.internal.TextRegistrar \
    com.google.mlkit.vision.text.bundled.common.BundledTextRecognizerCreator
do
    case "$cls" in
        *Registrar)
            if ! printf '%s\n' "$manifest" | grep -Fq "com.google.firebase.components:$cls\""; then
                echo "Missing from the Android manifest: $cls" >&2
                status=1
            fi
            ;;
    esac
    code=$("$analyzer" dex code --class "$cls" "$apk")
    if ! printf '%s\n' "$code" | grep -Fq '.method public constructor <init>()V'; then
        echo "Missing public no-argument constructor: $cls" >&2
        status=1
    fi
done
if [ "$status" -eq 0 ]; then
    echo "ML Kit component discovery and text reader constructors verified"
fi
exit "$status"
