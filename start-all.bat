@echo off
chcp 65001 >nul
setlocal enabledelayedexpansion
title IoT Platform - One-click Start

rem ============================================================
rem  One-click launcher for the IoT platform (local dev / demo)
rem  - Restores local secrets from the encrypted vault (never in Git)
rem  - Starts infrastructure containers if they are not running
rem  - Starts the 5 backend jars (skips ports already listening)
rem  - Starts Vite bound to 0.0.0.0 so 127.0.0.1 also works
rem  Usage: double-click this file, or run it from a cmd window.
rem  NOTE: all passwords / keys come from deploy/secrets.enc.json.
rem        The repo only ships .env.example templates with empty values.
rem ============================================================

set "ROOT=%~dp0"
set "JAVA_EXE=C:\Users\27773\.jdks\msjdk21\bin\java.exe"
set "NODE_EXE=C:\Users\27773\.workbuddy\binaries\node\versions\22.22.2-6\node.exe"
set "BACKEND=%ROOT%backend"
set "FRONTEND=%ROOT%frontend"
set "VITE_JS=%FRONTEND%\node_modules\vite\bin\vite.js"

echo ============================================================
echo   IoT Platform - one-click start
echo ============================================================
echo.

echo [0/4] Local secrets (encrypted vault)
if not exist "%ROOT%deploy\.env" (
  if exist "%ROOT%deploy\secrets.enc.json" (
    echo     [RESTORE] decrypting deploy\secrets.enc.json ...
    "%NODE_EXE%" "%ROOT%tools\secrets.mjs" materialize
    if errorlevel 1 (
      echo     [ERROR] Failed to decrypt the vault. Check IOT_SECRETS_PASSPHRASE
      echo             or deploy\.secrets.key, then try again.
      pause
      exit /b 1
    )
  ) else (
    echo     [ERROR] No deploy\.env and no deploy\secrets.enc.json found.
    echo             Copy deploy\.env.example to deploy\.env and fill in real values,
    echo             or restore the encrypted vault from your backup.
    pause
    exit /b 1
  )
)
if not exist "%ROOT%deploy\local-env.bat" (
  "%NODE_EXE%" "%ROOT%tools\secrets.mjs" materialize >nul
)
call "%ROOT%deploy\local-env.bat"
echo     [OK] secrets injected into this process (not written to the repo).
echo.

echo [1/4] Infrastructure
docker info >nul 2>&1
if errorlevel 1 (
  echo     [ERROR] Docker Desktop is NOT running.
  echo             Start Docker Desktop, wait until it is ready,
  echo             then double-click this script again.
  echo.
  pause
  exit /b 1
)
echo     [OK] Docker engine is available.

docker ps --format "{{.Names}}" 2>nul | findstr /C:"iot-mysql" >nul
if errorlevel 1 (
  echo     Starting MySQL / Redis / Nacos / EMQX ...
  docker compose --env-file "%ROOT%deploy\.env" -f "%ROOT%deploy\docker-compose.yml" up -d
) else (
  echo     [SKIP] containers already running
)

rem Containers need a few seconds to become healthy after a fresh start.
rem Starting the jars too early causes DB connection errors at login time.
echo     Waiting for MySQL to be ready ...
set /a DBTRIES=0
:DBWAIT
set /a DBTRIES+=1
docker inspect --format "{{.State.Health.Status}}" iot-mysql 2>nul | findstr /C:"healthy" >nul
if not errorlevel 1 goto DBREADY
if !DBTRIES! GEQ 20 goto DBTIMEOUT
ping -n 3 127.0.0.1 >nul
goto DBWAIT
:DBREADY
echo     [OK] MySQL is healthy.
goto DBDONE
:DBTIMEOUT
echo     [WARN] MySQL not healthy after ~40s; services may retry on their own.
:DBDONE
echo.

echo [2/4] Backend services
for %%M in (iot-auth iot-device iot-alarm iot-telemetry iot-gateway) do call :start_jar %%M
echo.

echo [3/4] Frontend (Vite)
netstat -ano | findstr /C:":5173 " | findstr /C:"LISTENING" >nul
if not errorlevel 1 (
  echo     [SKIP] frontend already listening on 5173
) else (
  echo     [START] frontend on 0.0.0.0:5173
  start "iot-web" /D "%FRONTEND%" /MIN "%NODE_EXE%" "%VITE_JS%" --host 0.0.0.0
)
echo.

echo [4/4] Waiting for the web UI ...
set /a TRIES=0
:WAIT
set /a TRIES+=1
curl.exe -s -o nul --max-time 2 http://127.0.0.1:5173/ >nul 2>&1
if not errorlevel 1 goto READY
if !TRIES! GEQ 20 goto TIMEOUT
ping -n 3 127.0.0.1 >nul
goto WAIT

:READY
echo.
echo   READY.
echo   ------------------------------------------------------------
echo   Web UI : http://localhost:5173/
echo            http://127.0.0.1:5173/
echo   API GW : http://127.0.0.1:9000   (API only, NOT a web page)
echo   Login  : admin / operator   (DEMO seed accounts - change before any public deploy)
echo            passwords: sql\02-data.sql / README section 18
echo   MQTT   : start-simulator.bat = 10 device clients
echo            EMQX total = 10 + 1 telemetry subscriber = 11
echo   ------------------------------------------------------------
echo   Services run in minimized windows. Closing THIS window
echo   does NOT stop them.
goto END

:TIMEOUT
echo.
echo   [WARN] Web UI not ready after ~40s. Check the minimized
echo          windows for startup errors.

:END
echo.
pause
exit /b

:start_jar
set "SVC=%~1"
set "PORT="
if "%SVC%"=="iot-auth"      set "PORT=8081"
if "%SVC%"=="iot-device"    set "PORT=8082"
if "%SVC%"=="iot-alarm"     set "PORT=8084"
if "%SVC%"=="iot-telemetry" set "PORT=8085"
if "%SVC%"=="iot-gateway"   set "PORT=9000"
netstat -ano | findstr /C:":%PORT% " | findstr /C:"LISTENING" >nul
if not errorlevel 1 (
  echo     [SKIP] %SVC% already listening on %PORT%
  exit /b
)
echo     [START] %SVC% on %PORT%
start "iot-%SVC%" /MIN "%JAVA_EXE%" -Dfile.encoding=UTF-8 -jar "%BACKEND%\%SVC%\target\%SVC%-1.0.0.jar"
exit /b
