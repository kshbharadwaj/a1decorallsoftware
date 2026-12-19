#!/usr/bin/env bash
# Build the native Windows EXE on Linux with mingw-w64.
#   sudo apt-get install mingw-w64
#   ./build.sh
set -euo pipefail
cd "$(dirname "$0")"
CXX="${CXX:-x86_64-w64-mingw32-g++}"
WINDRES="${WINDRES:-x86_64-w64-mingw32-windres}"
STRIP="${STRIP:-x86_64-w64-mingw32-strip}"

"$WINDRES" app.rc -O coff -o app.res
"$CXX" -O2 -std=c++17 -municode -mwindows -static \
  -Wall -Wextra -Wno-unused-parameter \
  -o A1-Decoration-Admin.exe main.cpp app.res \
  -lwinhttp -lcomctl32 -lgdiplus -lshell32 -lcrypt32 -lole32 -lcomdlg32 -lgdi32 -luser32 -lkernel32
"$STRIP" A1-Decoration-Admin.exe
ls -lh A1-Decoration-Admin.exe
file A1-Decoration-Admin.exe
