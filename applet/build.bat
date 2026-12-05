@echo off
rem Bien dich applet, the gia lap cho desktop, applet tham do va bo kiem thu vao thu muc out\
pushd "%~dp0"
if not exist lib\jcardsim-3.0.5.jar (
    echo Chua co lib\jcardsim-3.0.5.jar. Chay truoc: powershell -ExecutionPolicy Bypass -File tools\build-jcardsim.ps1
    popd
    exit /b 1
)
if exist out rmdir /s /q out
javac -encoding UTF-8 -cp lib\jcardsim-3.0.5.jar -d out src\vn\chungcu\smartcard\applet\*.java sim\vn\chungcu\smartcard\sim\*.java test\vn\chungcu\smartcard\applet\*.java
set ERR=%ERRORLEVEL%
popd
if not "%ERR%"=="0" (
    echo Bien dich that bai.
    exit /b %ERR%
)
echo Bien dich xong.
