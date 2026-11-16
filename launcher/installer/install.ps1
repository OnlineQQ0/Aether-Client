# Aether Launcher setup. Runs from the folder the installer unpacked itself into: app.zip sits next to this script.
# Installs for the current user only (no administrator rights): the program, shortcuts, and an entry in
# "Installed apps" with its own uninstaller. The game folder (AetherLauncher in the user profile) is not touched.
Add-Type -AssemblyName System.Windows.Forms, System.Drawing, System.IO.Compression.FileSystem
[System.Windows.Forms.Application]::EnableVisualStyles()

$version = '@VERSION@'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$target = Join-Path $env:LOCALAPPDATA 'Programs\Aether Launcher'

$bg = [System.Drawing.Color]::FromArgb(16, 14, 26)
$card = [System.Drawing.Color]::FromArgb(28, 25, 44)
$text = [System.Drawing.Color]::FromArgb(236, 233, 248)
$muted = [System.Drawing.Color]::FromArgb(150, 146, 172)
$accent = [System.Drawing.Color]::FromArgb(139, 92, 246)

$form = New-Object System.Windows.Forms.Form
$form.Text = 'Установка Aether Launcher'
$form.ClientSize = New-Object System.Drawing.Size(520, 300)
$form.StartPosition = 'CenterScreen'
$form.FormBorderStyle = 'FixedDialog'
$form.MaximizeBox = $false
$form.BackColor = $bg
$form.ForeColor = $text
$form.Font = New-Object System.Drawing.Font('Segoe UI', 10)

$title = New-Object System.Windows.Forms.Label
$title.Text = 'Aether Launcher'
$title.Font = New-Object System.Drawing.Font('Segoe UI Semibold', 22)
$title.AutoSize = $true
$title.Location = New-Object System.Drawing.Point(24, 20)
$form.Controls.Add($title)

$sub = New-Object System.Windows.Forms.Label
$sub.Text = "Версия $version. Устанавливается только для тебя, права администратора не нужны."
$sub.ForeColor = $muted
$sub.AutoSize = $true
$sub.Location = New-Object System.Drawing.Point(27, 66)
$form.Controls.Add($sub)

$pathLabel = New-Object System.Windows.Forms.Label
$pathLabel.Text = 'Папка программы'
$pathLabel.ForeColor = $muted
$pathLabel.AutoSize = $true
$pathLabel.Location = New-Object System.Drawing.Point(27, 104)
$form.Controls.Add($pathLabel)

$path = New-Object System.Windows.Forms.TextBox
$path.Text = $target
$path.BackColor = $card
$path.ForeColor = $text
$path.BorderStyle = 'FixedSingle'
$path.Location = New-Object System.Drawing.Point(28, 126)
$path.Size = New-Object System.Drawing.Size(376, 26)
$form.Controls.Add($path)

$browse = New-Object System.Windows.Forms.Button
$browse.Text = 'Выбрать'
$browse.FlatStyle = 'Flat'
$browse.BackColor = $card
$browse.Location = New-Object System.Drawing.Point(412, 124)
$browse.Size = New-Object System.Drawing.Size(80, 28)
$browse.Add_Click({
    $dialog = New-Object System.Windows.Forms.FolderBrowserDialog
    $dialog.Description = 'Куда поставить Aether Launcher'
    if ($dialog.ShowDialog() -eq 'OK') { $path.Text = Join-Path $dialog.SelectedPath 'Aether Launcher' }
})
$form.Controls.Add($browse)

$desktop = New-Object System.Windows.Forms.CheckBox
$desktop.Text = 'Ярлык на рабочем столе'
$desktop.Checked = $true
$desktop.AutoSize = $true
$desktop.Location = New-Object System.Drawing.Point(28, 164)
$form.Controls.Add($desktop)

$run = New-Object System.Windows.Forms.CheckBox
$run.Text = 'Запустить после установки'
$run.Checked = $true
$run.AutoSize = $true
$run.Location = New-Object System.Drawing.Point(240, 164)
$form.Controls.Add($run)

$status = New-Object System.Windows.Forms.Label
$status.Text = 'Игра, моды и настройки лежат отдельно, в папке AetherLauncher, и не меняются.'
$status.ForeColor = $muted
$status.Location = New-Object System.Drawing.Point(27, 200)
$status.Size = New-Object System.Drawing.Size(466, 40)
$form.Controls.Add($status)

$install = New-Object System.Windows.Forms.Button
$install.Text = 'Установить'
$install.FlatStyle = 'Flat'
$install.BackColor = $accent
$install.ForeColor = [System.Drawing.Color]::White
$install.Location = New-Object System.Drawing.Point(352, 248)
$install.Size = New-Object System.Drawing.Size(140, 34)
$form.Controls.Add($install)
$form.AcceptButton = $install

$cancel = New-Object System.Windows.Forms.Button
$cancel.Text = 'Отмена'
$cancel.FlatStyle = 'Flat'
$cancel.BackColor = $card
$cancel.Location = New-Object System.Drawing.Point(244, 248)
$cancel.Size = New-Object System.Drawing.Size(100, 34)
$cancel.Add_Click({ $form.Close() })
$form.Controls.Add($cancel)

function Say($message, $color) {
    $status.ForeColor = $color
    $status.Text = $message
    $form.Refresh()
}

function Shortcut($file, $exe) {
    $s = (New-Object -ComObject WScript.Shell).CreateShortcut($file)
    $s.TargetPath = $exe
    $s.WorkingDirectory = Split-Path $exe
    $s.Description = 'Aether Launcher'
    $s.Save()
}

$install.Add_Click({
    $dir = $path.Text.Trim()
    if ($dir -eq '') { Say 'Укажи папку программы.' ([System.Drawing.Color]::Salmon); return }
    $exe = Join-Path $dir 'Aether Launcher.exe'
    # a launcher or a game started from this folder keeps its files open
    $busy = Get-CimInstance Win32_Process | Where-Object { $_.ExecutablePath -and $_.ExecutablePath.StartsWith($dir, [System.StringComparison]::OrdinalIgnoreCase) }
    if ($busy) { Say 'Лаунчер или игра из этой папки сейчас запущены. Закрой их и нажми «Установить» ещё раз.' ([System.Drawing.Color]::Salmon); return }
    $install.Enabled = $false
    $cancel.Enabled = $false
    try {
        Say 'Распаковываю файлы…' $muted
        if (Test-Path $dir) {
            # an older copy: only the program's own parts are replaced
            foreach ($part in 'app', 'runtime', 'Aether Launcher.exe', 'Aether Launcher.ico', 'uninstall.ps1') {
                $old = Join-Path $dir $part
                if (Test-Path $old) { Remove-Item $old -Recurse -Force }
            }
        } else {
            New-Item -ItemType Directory -Path $dir -Force | Out-Null
        }
        [System.IO.Compression.ZipFile]::ExtractToDirectory((Join-Path $here 'app.zip'), $dir)
        Copy-Item (Join-Path $here 'uninstall.ps1') (Join-Path $dir 'uninstall.ps1') -Force

        if ($env:AETHER_SETUP_TEST) { $status.Text | Out-File (Join-Path $dir 'setup-test.txt'); $form.Close(); return }
        Say 'Создаю ярлыки…' $muted
        Shortcut (Join-Path ([Environment]::GetFolderPath('Programs')) 'Aether Launcher.lnk') $exe
        if ($desktop.Checked) { Shortcut (Join-Path ([Environment]::GetFolderPath('Desktop')) 'Aether Launcher.lnk') $exe }

        # the entry in "Installed apps"
        $key = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\AetherLauncher'
        New-Item -Path $key -Force | Out-Null
        $size = [int]((Get-ChildItem $dir -Recurse -File | Measure-Object Length -Sum).Sum / 1KB)
        Set-ItemProperty $key 'DisplayName' 'Aether Launcher'
        Set-ItemProperty $key 'DisplayVersion' $version
        Set-ItemProperty $key 'Publisher' 'Aether'
        Set-ItemProperty $key 'InstallLocation' $dir
        Set-ItemProperty $key 'DisplayIcon' $exe
        Set-ItemProperty $key 'UninstallString' ('powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File "' + (Join-Path $dir 'uninstall.ps1') + '"')
        Set-ItemProperty $key 'EstimatedSize' $size -Type DWord
        Set-ItemProperty $key 'NoModify' 1 -Type DWord
        Set-ItemProperty $key 'NoRepair' 1 -Type DWord

        Say 'Готово. Aether Launcher установлен.' ([System.Drawing.Color]::LightGreen)
        if ($run.Checked) { Start-Process $exe -WorkingDirectory $dir }
        Start-Sleep -Milliseconds 900
        $form.Close()
    } catch {
        Say ('Не получилось: ' + $_.Exception.Message) ([System.Drawing.Color]::Salmon)
        $install.Enabled = $true
        $cancel.Enabled = $true
    }
})

# dev: AETHER_SETUP_TEST=<folder> installs there by itself, without shortcuts, the registry entry or starting anything
if ($env:AETHER_SETUP_TEST) {
    $path.Text = $env:AETHER_SETUP_TEST
    $desktop.Checked = $false
    $run.Checked = $false
    $form.Add_Shown({ $install.PerformClick() })
}

[void]$form.ShowDialog()
