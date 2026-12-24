"""Builds the installer: launcher/dist/AetherLauncherSetup-<version>.exe.

The app folder (launcher/dist/Aether Launcher) is zipped, and Windows' own IExpress wraps the zip, the two scripts and
the setup window's pictures and fonts into one self-unpacking exe that silently runs install.ps1, whose WPF window does
the rest. No extra tools are needed.

    python launcher/installer/build_installer.py 2.13.0
"""
import os, shutil, subprocess, sys, zipfile

version = sys.argv[1] if len(sys.argv) > 1 else '0.0.0'
here = os.path.dirname(os.path.abspath(__file__))
launcher = os.path.dirname(here)
assets_root = os.path.join(launcher, '..', 'src', 'main', 'resources', 'assets', 'aether')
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
            if f.endswith('.jsa') and os.path.basename(root) == 'app':
                continue  # the launcher's class archive: made for this copy of the jar, on this computer
            full = os.path.join(root, f)
            z.write(full, os.path.relpath(full, app))

# the setup window: the night sky, the logo, the fonts and the icon of the launcher
assets = {
    'setup-bg.png': os.path.join(here, 'setup-bg.png'),
    'loading_logo.png': os.path.join(assets_root, 'textures', 'gui', 'loading_logo.png'),
    'inter_medium.ttf': os.path.join(assets_root, 'font', 'inter_medium.ttf'),
    'inter_semibold.ttf': os.path.join(assets_root, 'font', 'inter_semibold.ttf'),
    'icon.ico': os.path.join(launcher, 'icon.ico'),
}
for name, source in assets.items():
    shutil.copyfile(source, os.path.join(stage, name))

# Windows PowerShell reads a script as the system code page unless it starts with a byte order mark
for name in ('install.ps1', 'uninstall.ps1'):
    text = open(os.path.join(here, name), encoding='utf-8').read().replace('@VERSION@', version)
    open(os.path.join(stage, name), 'w', encoding='utf-8-sig', newline='\r\n').write(text)

names = ['app.zip', 'install.ps1', 'uninstall.ps1'] + list(assets)
files = '\n'.join('FILE%d="%s"' % (i, n) for i, n in enumerate(names))
entries = '\n'.join('%%FILE%d%%=' % i for i in range(len(names)))
sed = os.path.join(stage, 'setup.sed')
# no extraction animation: the setup window is the first thing anyone sees
open(sed, 'w', encoding='mbcs', newline='\r\n').write('''[Version]
Class=IEXPRESS
SEDVersion=3
[Options]
PackagePurpose=InstallApp
ShowInstallProgramWindow=1
HideExtractAnimation=1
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
AppLaunched=powershell.exe -NoProfile -STA -ExecutionPolicy Bypass -WindowStyle Hidden -File install.ps1
PostInstallCmd=<None>
AdminQuietInstCmd=
UserQuietInstCmd=
{files}
[SourceFiles]
SourceFiles0={stage}\\
[SourceFiles0]
{entries}
'''.format(out=made, stage=stage, files=files, entries=entries))

if os.path.exists(out):
    os.remove(out)
subprocess.run([os.path.join(os.environ['SystemRoot'], 'System32', 'iexpress.exe'), '/N', '/Q', sed])
assert os.path.isfile(made), 'IExpress made no file'
shutil.move(made, out)
shutil.rmtree(stage, ignore_errors=True)
print('%s  %.1f MB' % (out, os.path.getsize(out) / 1e6))
