@echo off
setlocal
cd /d "%~dp0"
if not exist build mkdir build
where windres >nul 2>nul || (echo ERROR: windres not found in PATH & exit /b 1)
where gcc >nul 2>nul || (echo ERROR: gcc not found in PATH & exit /b 1)
windres src\ARCH-SDR.rc -O coff -o build\ARCH-SDR.res || exit /b 1
gcc -municode -mwindows -Os -s -static -static-libgcc ^
  src\ARCH-SDR.c build\ARCH-SDR.res ^
  -lws2_32 -lshell32 -lole32 -o dist\ARCH-SDR.exe || exit /b 1
echo Built: dist\ARCH-SDR.exe
