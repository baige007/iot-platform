@echo off
chcp 65001 >nul
setlocal
title IoT Simulator - 10 MQTT clients

rem ============================================================
rem  Start the device simulator: one long-lived MQTT connection
rem  per device (10 by default), so EMQX shows 10 device clients
rem  plus 1 telemetry subscriber = 11 total connections.
rem
rem  This process writes telemetry continuously. Close this window
rem  to stop it. Run only ONE instance: two instances would use
rem  the same ClientIDs and kick each other offline.
rem
rem  Not part of start-all.bat on purpose - the simulator is a data
rem  generator for demos, not a business service.
rem ============================================================

set "ROOT=%~dp0"
set "JAVA_EXE=C:\Users\27773\.jdks\msjdk21\bin\java.exe"
set "NODE_EXE=C:\Users\27773\.workbuddy\binaries\node\versions\22.22.2-6\node.exe"
set "JAR=%ROOT%backend\iot-simulator\target\iot-simulator-1.0.0.jar"

if not exist "%JAR%" (
  echo [ERROR] %JAR% not found.
  echo         Build it first: mvn -pl iot-simulator -am package -DskipTests
  pause
  exit /b 1
)

rem application.yml uses ${IOT_DB_PASSWORD} with NO default value,
rem so the decrypted vault must be injected before the JVM starts.
if not exist "%ROOT%deploy\local-env.bat" (
  echo [RESTORE] decrypting deploy\secrets.enc.json ...
  "%NODE_EXE%" "%ROOT%tools\secrets.mjs" materialize
  if errorlevel 1 (
    echo [ERROR] Cannot decrypt the vault. Check deploy\.secrets.key.
    pause
    exit /b 1
  )
)
call "%ROOT%deploy\local-env.bat"

echo.
echo   Starting simulator: 10 devices / 10 independent MQTT connections
echo   Broker  : tcp://127.0.0.1:1883
echo   EMQX UI : http://localhost:18083  ^(Clients list^)
echo   Press Ctrl+C or close this window to stop.
echo.
"%JAVA_EXE%" -Dfile.encoding=UTF-8 -jar "%JAR%"
echo.
echo   Simulator stopped.
pause
exit /b
