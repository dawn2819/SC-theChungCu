@echo off
rem Bien dich roi chay toan bo ca kiem thu applet tren jCardSim
call "%~dp0build.bat" || exit /b 1
pushd "%~dp0"
chcp 65001 >nul
java -Dstdout.encoding=UTF-8 -cp "out;lib\jcardsim-3.0.5.jar" vn.chungcu.smartcard.applet.AppletTest
set ERR=%ERRORLEVEL%
popd
exit /b %ERR%
