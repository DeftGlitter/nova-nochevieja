#!/usr/bin/env bash
# Descarga lo que no se guarda en git: voz neuronal, biblioteca de voz y motor del modelo.
set -euo pipefail
cd "$(dirname "$0")"
LLAMA=b13806
SHERPA=1.13.8
VOZ=vits-piper-es_ES-sharvard-medium
S=https://github.com/k2-fsa/sherpa-onnx/releases/download
P=app/src/main
STRIP=${STRIP:-aarch64-linux-gnu-strip}   # apt install binutils-aarch64-linux-gnu
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
mkdir -p app/libs $P/assets/voz $P/jniLibs/arm64-v8a
curl -fL "$S/v$SHERPA/sherpa-onnx-$SHERPA.aar" -o app/libs/sherpa.aar
curl -fL "$S/tts-models/$VOZ.tar.bz2" | tar xj -C "$t"
cp "$t/$VOZ/es_ES-sharvard-medium.onnx" $P/assets/voz/voz.onnx
cp "$t/$VOZ"/{tokens.txt,MODEL_CARD} $P/assets/voz/
cp -r "$t/$VOZ/espeak-ng-data" $P/assets/voz/
find $P/assets/voz/espeak-ng-data -name '*_dict' ! -name es_dict ! -name en_dict -delete
curl -fL "https://github.com/ggml-org/llama.cpp/releases/download/$LLAMA/llama-$LLAMA-bin-android-arm64.tar.gz" | tar xz -C "$t"
b="$t/llama-$LLAMA"
for f in "$b"/libggml*.so "$b"/lib{llama,llama-common,llama-server-impl,mtmd}.so; do "$STRIP" -o "$P/jniLibs/arm64-v8a/$(basename "$f")" "$f"; done
rm -f $P/jniLibs/arm64-v8a/libggml-rpc.so
"$STRIP" -o $P/jniLibs/arm64-v8a/libllama_server.so "$b/llama-server"
echo Listo.
