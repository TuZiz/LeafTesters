@echo off
setlocal
cd /d "%~dp0"
set "mode=remember"
if /i "%~1"=="once" set "mode=once"
if /i "%~1"=="renew" set "mode=renew"
call :run
if errorlevel 1 exit /b 1
if /i not "%~1"=="verify" exit /b 0
set "mode=cached"
powershell.exe -NoProfile -NonInteractive -Command "Start-Sleep -Seconds 4"
:run
"C:\Program Files\Zulu\zulu-25\bin\java.exe" --enable-native-access=ALL-UNNAMED -Dleaf.qa.login=%mode% -jar dist\BedrockTester.jar connect 127.0.0.1 25976 examples\bedrock-qa.txt
exit /b %errorlevel%
