@echo off
setlocal
cd /d "%~dp0"
set "PYW=%USERPROFILE%\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\pythonw.exe"
if exist "%PYW%" (
    start "" "%PYW%" "%~dp0save_editor_gui.py"
    exit /b 0
)
where pythonw.exe >nul 2>nul
if not errorlevel 1 (
    start "" pythonw.exe "%~dp0save_editor_gui.py"
    exit /b 0
)
where pyw.exe >nul 2>nul
if not errorlevel 1 (
    start "" pyw.exe -3 "%~dp0save_editor_gui.py"
    exit /b 0
)
echo Python 3.10+ with Tkinter was not found.
echo Run: pythonw save_editor_gui.py
pause
