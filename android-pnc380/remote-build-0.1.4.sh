#!/bin/bash
set -euo pipefail
BUILD=/home/by2aa/arch-sdr-pnc380-build-0.1.4
if [ -e "$BUILD" ]; then
  echo "build dir exists: $BUILD" >&2
  exit 2
fi
mkdir -p "$BUILD"
tar -xzf /tmp/ARCH-SDR-PNC380-build-0.1.4.tgz -C "$BUILD"
cd "$BUILD"
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME=/srv/build/android-sdk
export ANDROID_SDK_ROOT=/srv/build/android-sdk
gradle --no-daemon assembleRelease --stacktrace
ls -la app/build/outputs/apk/release/
