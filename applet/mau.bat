@echo off
rem Sinh bo mau tuan 1 (khoa cong khai, payload, chu ky DER, nhat ky APDU) vao mau\mauTuan1.json
call "%~dp0build.bat" || exit /b 1
pushd "%~dp0"
chcp 65001 >nul
java -Dstdout.encoding=UTF-8 -cp "out;lib\jcardsim-3.0.5.jar" vn.chungcu.smartcard.applet.MauTuan1 mau\mauTuan1.json
set ERR=%ERRORLEVEL%
popd
exit /b %ERR%
