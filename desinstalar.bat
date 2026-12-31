@echo off
rem Desinstala FormsPilot: borra solo los archivos que copio el instalador. Con --si no pregunta.
setlocal
set "DIR=%~dp0"
set "DIR=%DIR:~0,-1%"
set "CLAVE=HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\FormsPilot"
if not exist "%DIR%\FORMS_HOME.txt" (
  echo Esta carpeta no contiene una instalacion de FormsPilot.
  if /i not "%~1"=="--si" pause
  exit /b 1
)
if /i "%~1"=="--si" goto borrar
echo Se desinstalara FormsPilot de:
echo   "%DIR%"
echo Los demas archivos de esa carpeta no se borran.
set "RESPUESTA="
set /p "RESPUESTA=Desea continuar? (s/n): "
if /i not "%RESPUESTA%"=="s" exit /b 1

:borrar
for %%F in (formstool.exe OracleFormsPLSQLExtractor.jar lib\frmjdapi.jar) do (
  if exist "%DIR%\%%F" del /f /q "%DIR%\%%F" >nul 2>nul
  if exist "%DIR%\%%F" (
    echo No se pudo borrar %%F. Cierre los programas que lo usen y vuelva a intentar.
    if /i not "%~1"=="--si" pause
    exit /b 1
  )
)
del /f /q "%DIR%\FORMS_JAVA.txt" "%DIR%\FORMS_HOME.txt" >nul 2>nul
rmdir "%DIR%\lib" >nul 2>nul
rem La entrada de Windows se quita solo si corresponde a esta carpeta.
for /f "tokens=2,*" %%A in ('reg query "%CLAVE%" /v InstallLocation 2^>nul ^| findstr /c:"REG_SZ"') do (
  if /i "%%B"=="%DIR%" reg delete "%CLAVE%" /f >nul 2>nul
)
echo FormsPilot se desinstalo.
if /i not "%~1"=="--si" pause
rem Un .bat puede borrarse a si mismo si todo queda en una sola linea.
(goto) 2>nul & cd /d "%TEMP%" & del /f /q "%~f0" & rmdir "%DIR%" 2>nul & cmd /c exit 0
