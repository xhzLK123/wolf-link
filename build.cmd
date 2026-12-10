@echo off
setlocal
set "WOLF_ROOT=%~dp0.."
for %%I in ("%WOLF_ROOT%") do set "WOLF_ROOT=%%~fI"
set "GRADLE_USER_HOME=%WOLF_ROOT%\.cache\gradle"
set "TEMP=%WOLF_ROOT%\.tmp"
set "TMP=%TEMP%"
if not exist "%TEMP%" mkdir "%TEMP%"
set "JAVA_TOOL_OPTIONS=-Djava.io.tmpdir=%TEMP%"
call "%~dp0mod\gradlew.bat" -p "%~dp0mod" --no-daemon --console=plain --max-workers=4 build %*
exit /b %ERRORLEVEL%
