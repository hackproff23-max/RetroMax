#!/usr/bin/env bash
# Baixa os cores libretro (buildbot oficial) e coloca em jniLibs como libcore_<sistema>.so
BASE=https://buildbot.libretro.com/nightly/android/latest
declare -A CORES=( [gba]=mgba [snes]=snes9x [md]=genesis_plus_gx [n64]=mupen64plus_next_gles3 [32x]=picodrive )
for abi in arm64-v8a armeabi-v7a; do
  mkdir -p "app/src/main/jniLibs/$abi"
  for k in "${!CORES[@]}"; do
    c=${CORES[$k]}
    tmp=$(mktemp -d)
    if curl -fsSL "$BASE/$abi/${c}_libretro_android.so.zip" -o "$tmp/c.zip" && unzip -o -q "$tmp/c.zip" -d "$tmp"; then
      mv "$tmp/${c}_libretro_android.so" "app/src/main/jniLibs/$abi/libcore_$k.so"
      echo "OK  $abi $k"
    else
      echo "AVISO: core $c ($abi) não baixou"
    fi
    rm -rf "$tmp"
  done
done
ls -la app/src/main/jniLibs/*
