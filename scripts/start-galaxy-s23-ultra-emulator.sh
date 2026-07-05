#!/usr/bin/env bash
set -euo pipefail

ANDROID_HOME="${ANDROID_HOME:-"$HOME/Library/Android/sdk"}"
EMULATOR="$ANDROID_HOME/emulator/emulator"

exec "$EMULATOR" \
  -avd Galaxy_S23_Ultra \
  -no-snapshot \
  -no-boot-anim \
  -gpu swiftshader_indirect
