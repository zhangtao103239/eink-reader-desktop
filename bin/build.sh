#!/usr/bin/env bash
# 构建：javac 编译 -> 生成可执行 jar
set -e
DIR="$(cd "$(dirname "$(readlink -f "$0")")/.." && pwd)"
JAVA_BIN="${JAVA_HOME:-/home/zhangtao/jdk17}/bin"
rm -rf "$DIR/build/classes"
mkdir -p "$DIR/build/classes" "$DIR/dist"
"$JAVA_BIN/javac" -encoding UTF-8 -d "$DIR/build/classes" $(find "$DIR/src" -name '*.java')
"$JAVA_BIN/jar" cfe "$DIR/dist/eink-reader.jar" dev.zht.einkreader.App -C "$DIR/build/classes" . -C "$DIR/src/resources" .
echo "构建完成: $DIR/dist/eink-reader.jar"
