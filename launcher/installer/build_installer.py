"""Builds the installer: launcher/dist/AetherLauncherSetup-<version>.exe.

The app folder (launcher/dist/Aether Launcher) is zipped, and Windows' own IExpress wraps the zip with the two
scripts into one self-unpacking exe that runs install.ps1. No extra tools are needed.

    python launcher/installer/build_installer.py 2.12.0
"""
import os, shutil, subprocess, sys, zipfile

version = sys.argv[1] if len(sys.argv) > 1 else '0.0.0'
here = os.path.dirname(os.path.abspath(__file__))
launcher = os.path.dirname(here)
app = os.path.join(launcher, 'dist', 'Aether Launcher')
# IExpress refuses paths with spaces, and the project folder has one: the work is done beside it
stage = os.path.join(os.path.expanduser('~'), '.aether-installer-build')
out = os.path.join(launcher, 'dist', 'AetherLauncherSetup-%s.exe' % version)
made = os.path.join(stage, 'setup.exe')
assert os.path.isfile(os.path.join(app, 'Aether Launcher.exe')), 'build the app first: ' + app

shutil.rmtree(stage, ignore_errors=True)
os.makedirs(stage)
with zipfile.ZipFile(os.path.join(stage, 'app.zip'), 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as z:
    for root, _, files in os.walk(app):
        for f in files:
            full = os.path.join(root, f)
            z.write(full, os.path.relpath(full, app))
# Windows PowerShell reads a script as the system code page unless it starts with a byte order mark
for name in ('install.ps1', 'uninstall.ps1'):
    text = open(os.path.join(here, name), encoding='utf-8').read().replace('@VERSION@', version)
    open(os.path.join(stage, name), 'w', encoding='utf-8-sig', newline='\r\n').write(text)

sed = os.path.join(stage, 'setup.sed')
open(sed, 'w', encoding='mbcs', newline='\r\n').write('''[Version]
Class=IEXPRESS
SEDVersion=3
[Options]
PackagePurpose=InstallApp
ShowInstallProgramWindow=1
HideExtractAnimation=0
UseLongFileName=1
InsideCompressed=0
CAB_FixedSize=0
CAB_ResvCodeSigning=0
RebootMode=N
InstallPrompt=%InstallPrompt%
DisplayLicense=%DisplayLicense%
FinishMessage=%FinishMessage%
TargetName=%TargetName%
FriendlyName=%FriendlyName%
AppLaunched=%AppLaunched%
PostInstallCmd=%PostInstallCmd%
AdminQuietInstCmd=%AdminQuietInstCmd%
UserQuietInstCmd=%UserQuietInstCmd%
SourceFiles=SourceFiles
[Strings]
InstallPrompt=
DisplayLicense=
FinishMessage=
TargetName={out}
FriendlyName=Aether Launcher
AppLaunched=powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File install.ps1
PostInstallCmd=<None>
AdminQuietInstCmd=
UserQuietInstCmd=
FILE0="app.zip"
FILE1="install.ps1"
FILE2="uninstall.ps1"
[SourceFiles]
SourceFiles0={stage}\\
[SourceFiles0]
%FILE0%=
%FILE1%=
%FILE2%=
'''.format(out=made, stage=stage))

if os.path.exists(out):
    os.remove(out)
subprocess.run([os.path.join(os.environ['SystemRoot'], 'System32', 'iexpress.exe'), '/N', '/Q', sed])
assert os.path.isfile(made), 'IExpress made no file'
shutil.move(made, out)
shutil.rmtree(stage, ignore_errors=True)
print('%s  %.1f MB' % (out, os.path.getsize(out) / 1e6))
