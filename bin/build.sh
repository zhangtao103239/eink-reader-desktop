#!/usr/bin/env bash
# 构建：javac 编译 -> 生成可执行 jar
set -e
DIR="$(cd "$(dirname "$(readlink -f "$0")")/.." && pwd)"
JAVA_BIN="${JAVA_HOME:-/home/zhangtao/jdk17}/bin"
rm -rf "$DIR/build/classes"
mkdir -p "$DIR/build/classes" "$DIR/dist"
cd "$DIR/build"
CP="$DIR/libs/onnxruntime-1.20.0.jar"
if [ ! -f "$CP" ]; then
  echo "缺少 $CP（ONNX Runtime Java 库），请放入 libs/ 目录" >&2
  exit 1
fi
"$JAVA_BIN/javac" -encoding UTF-8 -cp "$CP" -d "$DIR/build/classes" $(find "$DIR/src" -name '*.java')
# 解出 onnxruntime 类 + 本机平台原生库（只保留 linux-aarch64 / linux-x64），随 jar 一起打包
rm -rf "$DIR/build/ort" && mkdir -p "$DIR/build/ort"
(cd "$DIR/build/ort" && "$JAVA_BIN/jar" xf "$CP" && rm -rf ai/onnxruntime/native/linux-x86 \
  ai/onnxruntime/native/osx* ai/onnxruntime/native/android* ai/onnxruntime/native/win*)
rm -f "$DIR/dist/eink-reader.jar"
"$JAVA_BIN/jar" cfe "$DIR/dist/eink-reader.jar" dev.zht.einkreader.App \
  -C "$DIR/build/classes" . -C "$DIR/src/resources" . -C "$DIR/build/ort" .
echo "构建完成: $DIR/dist/eink-reader.jar"
