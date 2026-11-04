@echo off
setlocal
rem Align the Windows console, Maven and forked test JVM encodings.
for /f "tokens=2 delims=:" %%C in ('chcp') do set "TEST_PREVIOUS_CODEPAGE=%%C"
chcp 65001 >nul
set "MAVEN_OPTS=%MAVEN_OPTS% -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8"
pushd "%~dp0"
call mvnw.cmd -q clean test "-DargLine=-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8" %*
set "TEST_EXIT_CODE=%ERRORLEVEL%"
popd
if defined TEST_PREVIOUS_CODEPAGE chcp %TEST_PREVIOUS_CODEPAGE% >nul
exit /b %TEST_EXIT_CODE%