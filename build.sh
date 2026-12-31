#!/bin/bash
# usage: build.sh [slim|full|all]  (default all)
set -e
export JAVA_HOME=${JAVA_HOME:-$HOME/workspace/jdk17}
export PATH=$JAVA_HOME/bin:$PATH
SDK=${ANDROID_SDK:-$HOME/workspace/android-sdk}
BT=$SDK/build-tools/34.0.0
APP=$(cd "$(dirname "$0")" && pwd)/app
OUT=$(cd "$(dirname "$0")" && pwd)/build
MODEL=$HOME/workspace/tinyasr-cli/models/zh.tzf.gz

build_one() {
  local variant=$1 outfile=$2
  cd $HOME && rm -rf $OUT && mkdir -p $OUT/classes $OUT/dex $OUT/assets
  cp $APP/assets/* $OUT/assets/
  if [ "$variant" = "full" ]; then cp $MODEL $OUT/assets/zh.tzf.gz; fi
  $BT/aapt2 compile --dir $APP/res -o $OUT/res.zip
  $BT/aapt2 link -o $OUT/base.apk -I $SDK/platforms/android-34/android.jar \
    --manifest $APP/AndroidManifest.xml -A $OUT/assets $OUT/res.zip
  javac -encoding UTF-8 -source 17 -target 17 -cp $SDK/platforms/android-34/android.jar \
    -d $OUT/classes $(find $APP/src -name '*.java')
  $BT/d8 --lib $SDK/platforms/android-34/android.jar --output $OUT/dex \
    $(find $OUT/classes -name '*.class')
  cd $OUT && cp base.apk unsigned.apk
  zip -q unsigned.apk -j dex/classes.dex
  mkdir -p lib/arm64-v8a && cp $APP/lib/arm64-v8a/libtinyasr.so lib/arm64-v8a/
  zip -q -0 unsigned.apk lib/arm64-v8a/libtinyasr.so
  $BT/zipalign -f 4 unsigned.apk aligned.apk
  # Signing: set KEYSTORE, KEY_ALIAS, KEYSTORE_PASS (env) for release;
  # defaults to local debug keystore for development builds.
  KS=${KEYSTORE:-$HOME/workspace/voice-ime/debug.keystore}
  ALIAS=${KEY_ALIAS:-androiddebugkey}
  if [ -n "$KEYSTORE_PASS" ]; then
    $BT/apksigner sign --ks "$KS" --ks-key-alias "$ALIAS" \
      --ks-pass env:KEYSTORE_PASS --key-pass env:KEYSTORE_PASS --out $outfile aligned.apk
  else
    $BT/apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --out $outfile aligned.apk
  fi
  $BT/apksigner verify $outfile
  ls -la $outfile
}
case "${1:-all}" in
  slim) build_one slim $HOME/workspace/your_files/voice-ime.apk ;;
  full) build_one full $HOME/workspace/your_files/voice-ime-full.apk ;;
  all)  build_one slim $HOME/workspace/your_files/voice-ime.apk
        build_one full $HOME/workspace/your_files/voice-ime-full.apk ;;
esac
