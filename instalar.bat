@echo off
rem Abre el instalador guiado; tambien sirve con doble clic. Con --si recompila sin preguntar.
where python >nul 2>nul
if errorlevel 1 (
  echo No se encontro Python 3.8 o superior en el PATH. Instalelo y vuelva a intentar.
  pause
  exit /b 1
)
python "%~dp0instalar.py" %*
set RC=%ERRORLEVEL%
if "%~1"=="" pause
exit /b %RC%
