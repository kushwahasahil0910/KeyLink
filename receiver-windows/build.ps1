# Builds dist\KeyLinkReceiver.exe. Run in PowerShell from this folder.
$ErrorActionPreference = "Stop"
python -m pip install -r requirements.txt pyinstaller pytest
python -m pytest -q
python -m PyInstaller --noconfirm --onefile --noconsole --name KeyLinkReceiver --collect-submodules zeroconf --hidden-import pystray._win32 launcher.py
