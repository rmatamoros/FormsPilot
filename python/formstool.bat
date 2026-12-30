@echo off
rem Lanza formstool desde cualquier carpeta: formstool comparar, formstool list x.pll, ...
set PYTHONPATH=%~dp0;%PYTHONPATH%
python -m formstool %*
