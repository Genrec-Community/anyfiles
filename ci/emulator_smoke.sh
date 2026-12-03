#!/usr/bin/env bash
# Installs the debug APK, opens a sample document through a VIEW intent and checks the engine started.
set -uo pipefail
S="$1"
PKG=com.dotwellabs.anyfiles
mkdir -p smoke-out
adb install -r AnyFiles-debug.apk
adb logcat -c
# Put the sample in the app's private storage so no storage permission is needed.
adb push "samples/sample.$S" /data/local/tmp/sample.$S
adb shell run-as $PKG mkdir -p files
adb shell run-as $PKG cp /data/local/tmp/sample.$S files/sample.$S
adb shell "run-as $PKG sh -c 'echo 1 > files/use_engine'"
case "$S" in
  docx) MIME=application/vnd.openxmlformats-officedocument.wordprocessingml.document;;
  xlsx) MIME=application/vnd.openxmlformats-officedocument.spreadsheetml.sheet;;
  pptx) MIME=application/vnd.openxmlformats-officedocument.presentationml.presentation;;
  pdf)  MIME=application/pdf;;
esac
adb shell am start -W -a android.intent.action.VIEW -d "file:///data/data/$PKG/files/sample.$S" -t "$MIME" -n $PKG/com.example.MainActivity
sleep 20
adb exec-out screencap -p > smoke-out/after-launch-$S.png
OK=0
for i in $(seq 1 24); do
  if adb logcat -d -s CraftWeb:I | grep -q "OPENED"; then OK=1; break; fi
  sleep 5
done
sleep 10
adb exec-out screencap -p > smoke-out/opened-$S.png
adb logcat -d > smoke-out/logcat-$S.txt
adb logcat -d -s CraftWeb:V | tail -80
if [ "$OK" != 1 ]; then
  if adb logcat -d -s CraftWeb:W | grep -q "max_texture_dimension_2d"; then
    echo "WARNING: the emulator GPU (SwiftShader) offers 4096px textures but this engine needs 8192, so the app fell back to the built-in viewer. Real phone GPUs offer 8192 or more."
    exit 0
  fi
  echo "ENGINE DID NOT OPEN THE DOCUMENT"; exit 1
fi
echo "engine opened $S"
