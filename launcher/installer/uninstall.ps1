# Removes Aether Launcher: the program folder this script is in, the shortcuts, the "Installed apps" entry.
# The game folder (AetherLauncher in the user profile: mods, settings, worlds) stays.
Add-Type -AssemblyName System.Windows.Forms
$dir = Split-Path -Parent $MyInvocation.MyCommand.Path
$answer = [System.Windows.Forms.MessageBox]::Show("Удалить Aether Launcher?`n`nИгра, моды, настройки и миры останутся в папке AetherLauncher в твоём профиле.", 'Aether Launcher', 'YesNo', 'Question')
if ($answer -ne 'Yes') { exit }
$busy = Get-CimInstance Win32_Process | Where-Object { $_.ExecutablePath -and $_.ExecutablePath.StartsWith($dir, [System.StringComparison]::OrdinalIgnoreCase) }
if ($busy) {
    [void][System.Windows.Forms.MessageBox]::Show('Лаунчер или игра сейчас запущены. Закрой их и повтори удаление.', 'Aether Launcher', 'OK', 'Warning')
    exit
}
foreach ($link in (Join-Path ([Environment]::GetFolderPath('Programs')) 'Aether Launcher.lnk'), (Join-Path ([Environment]::GetFolderPath('Desktop')) 'Aether Launcher.lnk')) {
    if (Test-Path $link) { Remove-Item $link -Force }
}
Remove-Item 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\AetherLauncher' -Recurse -Force -ErrorAction SilentlyContinue
# the folder can't be removed by a script running from inside it: a separate command does it a moment later
Start-Process cmd.exe -ArgumentList ('/c ping -n 3 127.0.0.1 >nul & rmdir /s /q "' + $dir + '"') -WindowStyle Hidden
[void][System.Windows.Forms.MessageBox]::Show('Aether Launcher удалён.', 'Aether Launcher', 'OK', 'Information')
