#!/bin/bash
# Fetch the Muse library (MIT) and Opus (BSD), fit them to Android 9 and build Opus for arm64. Once, before build.sh.
# Needs git, cmake, and NDK 28.2.13676358: sdkmanager "ndk;28.2.13676358"
set -euo pipefail
cd "$(dirname "$0")"
. ./env.sh
LIB=muse-gadget-android; COMMIT=0c4d5f9d594beb4a96fae9c0075c47a54c755030
if [ ! -d $LIB ]; then
  git clone -q https://github.com/muserooms/muse-gadget-android.git $LIB.part
  git -C $LIB.part checkout -q $COMMIT
  git -C $LIB.part apply ../library.patch # minSdk 28, choice of microphone mode, own Opus on Android 9
  mv $LIB.part $LIB
fi
mkdir -p opus
if [ ! -d opus/opus-1.5.2 ]; then
  curl -fsSL -o opus/opus.tar.gz https://downloads.xiph.org/releases/opus/opus-1.5.2.tar.gz
  echo "65c1d2f78b9f2fb20082c38cbe47c951ad5839345876e46941612ee87f9a7ce1  opus/opus.tar.gz" | shasum -a 256 -c - >/dev/null
  tar -xzf opus/opus.tar.gz -C opus
fi
NDK=$SDK/ndk/28.2.13676358
TC=$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin | head -1)
OUT=$LIB/media-rtc/src/main/jniLibs/arm64-v8a; mkdir -p "$OUT"
cmake -S opus/opus-1.5.2 -B opus/build -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DBUILD_SHARED_LIBS=OFF -DCMAKE_POLICY_VERSION_MINIMUM=3.5 > opus/cmake.log
cmake --build opus/build --target opus -j4 >> opus/cmake.log
"$TC/aarch64-linux-android28-clang" -shared -fPIC -O2 -Wall -Iopus/opus-1.5.2/include \
  "$LIB/native/opus/muse_opus_jni.c" opus/build/libopus.a -lm -Wl,-z,max-page-size=16384 -Wl,-s -o "$OUT/libmuse_opus.so"
ls -l "$OUT/libmuse_opus.so"
