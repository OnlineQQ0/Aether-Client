# Aether Launcher setup. Runs from the folder the installer unpacked itself into: app.zip and the pictures sit next
# to this script. Installs for the current user only (no administrator rights): the program, shortcuts, and an entry
# in "Installed apps" with its own uninstaller. The game folder (AetherLauncher in the user profile) is not touched.
# The window is WPF, which every Windows has, drawn the way the launcher looks.
Add-Type -AssemblyName PresentationFramework, PresentationCore, WindowsBase, System.IO.Compression.FileSystem, System.Windows.Forms

$version = '@VERSION@'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$key = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\AetherLauncher'
$installed = Get-ItemProperty $key -ErrorAction SilentlyContinue
$target = if ($installed -and $installed.InstallLocation) { $installed.InstallLocation } else { Join-Path $env:LOCALAPPDATA 'Programs\Aether Launcher' }

# The launcher's language: the one already chosen in it, otherwise the language of Windows. The choice made here is
# written to the launcher's settings, so it starts in that language.
$settings = Join-Path $env:USERPROFILE 'AetherLauncher\launcher.properties'
$saved = if (Test-Path $settings) { Select-String -Path $settings -Pattern '^language=(\w+)' | Select-Object -First 1 } else { $null }
$script:english = if ($saved) { $saved.Matches[0].Groups[1].Value -eq 'en' } else { (Get-UICulture).TwoLetterISOLanguageName -ne 'ru' }
function T($ru, $en) { if ($script:english) { $en } else { $ru } }

[xml]$xaml = @'
<Window xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation"
        xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml"
        Title="Aether Launcher" Width="560" Height="360" WindowStyle="None" AllowsTransparency="True"
        Background="Transparent" ResizeMode="NoResize" WindowStartupLocation="CenterScreen" UseLayoutRounding="True">
  <Window.Resources>
    <SolidColorBrush x:Key="Text" Color="#FFFFFF"/>
    <SolidColorBrush x:Key="Dim" Color="#A4A8B4"/>
    <SolidColorBrush x:Key="Muted" Color="#686B76"/>
    <LinearGradientBrush x:Key="Edge" StartPoint="0,0" EndPoint="1,1">
      <GradientStop Color="#8A5CFF" Offset="0"/>
      <GradientStop Color="#B79BFF" Offset="0.5"/>
      <GradientStop Color="#5B34C9" Offset="1"/>
    </LinearGradientBrush>

    <Style x:Key="Glass" TargetType="Button">
      <Setter Property="Foreground" Value="#E6E8EE"/>
      <Setter Property="FontSize" Value="13"/>
      <Setter Property="Cursor" Value="Hand"/>
      <Setter Property="Template">
        <Setter.Value>
          <ControlTemplate TargetType="Button">
            <Border x:Name="Plate" CornerRadius="10" Background="#E00A0A12" BorderBrush="#1FFFFFFF" BorderThickness="1">
              <ContentPresenter HorizontalAlignment="Center" VerticalAlignment="Center"/>
            </Border>
            <ControlTemplate.Triggers>
              <Trigger Property="IsMouseOver" Value="True">
                <Setter TargetName="Plate" Property="Background" Value="#F0161226"/>
                <Setter TargetName="Plate" Property="BorderBrush" Value="#998A5CFF"/>
              </Trigger>
              <Trigger Property="IsPressed" Value="True">
                <Setter TargetName="Plate" Property="Background" Value="#F0070710"/>
              </Trigger>
              <Trigger Property="IsEnabled" Value="False">
                <Setter TargetName="Plate" Property="Opacity" Value="0.45"/>
              </Trigger>
            </ControlTemplate.Triggers>
          </ControlTemplate>
        </Setter.Value>
      </Setter>
    </Style>

    <Style x:Key="Primary" TargetType="Button">
      <Setter Property="Foreground" Value="#FFFFFF"/>
      <Setter Property="FontSize" Value="15"/>
      <Setter Property="Cursor" Value="Hand"/>
      <Setter Property="Template">
        <Setter.Value>
          <ControlTemplate TargetType="Button">
            <Grid>
              <Border x:Name="Glow" CornerRadius="12" Margin="-6" Background="#8A5CFF" Opacity="0">
                <Border.Effect><BlurEffect Radius="16"/></Border.Effect>
              </Border>
              <Border x:Name="Plate" CornerRadius="12" Background="#0F111B" BorderBrush="{StaticResource Edge}" BorderThickness="1.2">
                <ContentPresenter HorizontalAlignment="Center" VerticalAlignment="Center"/>
              </Border>
            </Grid>
            <ControlTemplate.Triggers>
              <Trigger Property="IsMouseOver" Value="True">
                <Setter TargetName="Plate" Property="Background" Value="#1A1433"/>
                <Setter TargetName="Glow" Property="Opacity" Value="0.28"/>
              </Trigger>
              <Trigger Property="IsPressed" Value="True">
                <Setter TargetName="Plate" Property="Background" Value="#0B0913"/>
              </Trigger>
              <Trigger Property="IsEnabled" Value="False">
                <Setter TargetName="Plate" Property="Opacity" Value="0.45"/>
              </Trigger>
            </ControlTemplate.Triggers>
          </ControlTemplate>
        </Setter.Value>
      </Setter>
    </Style>

    <Style x:Key="Switch" TargetType="CheckBox">
      <Setter Property="Foreground" Value="#A4A8B4"/>
      <Setter Property="FontSize" Value="13"/>
      <Setter Property="Cursor" Value="Hand"/>
      <Setter Property="Template">
        <Setter.Value>
          <ControlTemplate TargetType="CheckBox">
            <StackPanel Orientation="Horizontal" Background="Transparent">
              <Grid Width="32" Height="18">
                <Border x:Name="Track" CornerRadius="7" Background="#E00A0A12" BorderBrush="#1FFFFFFF" BorderThickness="1"/>
                <Border x:Name="Lit" CornerRadius="7" Background="#2A1E4F" BorderBrush="{StaticResource Edge}" BorderThickness="1" Opacity="0"/>
                <Border x:Name="Knob" Width="10" Height="10" CornerRadius="3" Background="#686B76" HorizontalAlignment="Left" Margin="4,0,0,0">
                  <Border.RenderTransform><TranslateTransform x:Name="Slide" X="0"/></Border.RenderTransform>
                </Border>
              </Grid>
              <ContentPresenter Margin="10,0,0,0" VerticalAlignment="Center"/>
            </StackPanel>
            <ControlTemplate.Triggers>
              <Trigger Property="IsChecked" Value="True">
                <Trigger.EnterActions>
                  <BeginStoryboard>
                    <Storyboard>
                      <DoubleAnimation Storyboard.TargetName="Slide" Storyboard.TargetProperty="X" To="14" Duration="0:0:0.15"><DoubleAnimation.EasingFunction><QuadraticEase EasingMode="EaseOut"/></DoubleAnimation.EasingFunction></DoubleAnimation>
                      <DoubleAnimation Storyboard.TargetName="Lit" Storyboard.TargetProperty="Opacity" To="1" Duration="0:0:0.15"/>
                    </Storyboard>
                  </BeginStoryboard>
                </Trigger.EnterActions>
                <Trigger.ExitActions>
                  <BeginStoryboard>
                    <Storyboard>
                      <DoubleAnimation Storyboard.TargetName="Slide" Storyboard.TargetProperty="X" To="0" Duration="0:0:0.15"><DoubleAnimation.EasingFunction><QuadraticEase EasingMode="EaseOut"/></DoubleAnimation.EasingFunction></DoubleAnimation>
                      <DoubleAnimation Storyboard.TargetName="Lit" Storyboard.TargetProperty="Opacity" To="0" Duration="0:0:0.15"/>
                    </Storyboard>
                  </BeginStoryboard>
                </Trigger.ExitActions>
                <Setter TargetName="Knob" Property="Background" Value="#F2EFFF"/>
              </Trigger>
              <Trigger Property="IsMouseOver" Value="True">
                <Setter Property="Foreground" Value="#FFFFFF"/>
              </Trigger>
              <Trigger Property="IsEnabled" Value="False">
                <Setter Property="Opacity" Value="0.45"/>
              </Trigger>
            </ControlTemplate.Triggers>
          </ControlTemplate>
        </Setter.Value>
      </Setter>
    </Style>

    <Style x:Key="Chip" TargetType="Button">
      <Setter Property="Foreground" Value="#A4A8B4"/>
      <Setter Property="FontSize" Value="12"/>
      <Setter Property="Cursor" Value="Hand"/>
      <Setter Property="Template">
        <Setter.Value>
          <ControlTemplate TargetType="Button">
            <Border CornerRadius="10" Background="{TemplateBinding Background}" BorderBrush="{TemplateBinding BorderBrush}" BorderThickness="1" Padding="12,0,12,0">
              <ContentPresenter HorizontalAlignment="Center" VerticalAlignment="Center"/>
            </Border>
            <ControlTemplate.Triggers>
              <Trigger Property="IsMouseOver" Value="True">
                <Setter Property="Foreground" Value="#FFFFFF"/>
              </Trigger>
            </ControlTemplate.Triggers>
          </ControlTemplate>
        </Setter.Value>
      </Setter>
    </Style>

    <Style x:Key="Bare" TargetType="Button">
      <Setter Property="Foreground" Value="#A4A8B4"/>
      <Setter Property="Cursor" Value="Hand"/>
      <Setter Property="Template">
        <Setter.Value>
          <ControlTemplate TargetType="Button">
            <Border x:Name="Plate" CornerRadius="8" Background="Transparent">
              <ContentPresenter HorizontalAlignment="Center" VerticalAlignment="Center"/>
            </Border>
            <ControlTemplate.Triggers>
              <Trigger Property="IsMouseOver" Value="True">
                <Setter TargetName="Plate" Property="Background" Value="#24FFFFFF"/>
                <Setter Property="Foreground" Value="#FFFFFF"/>
              </Trigger>
            </ControlTemplate.Triggers>
          </ControlTemplate>
        </Setter.Value>
      </Setter>
    </Style>
  </Window.Resources>

  <Border x:Name="Frame" CornerRadius="16" BorderBrush="#22FFFFFF" BorderThickness="1">
    <Border.Background>
      <ImageBrush x:Name="Sky" Stretch="UniformToFill"/>
    </Border.Background>
    <Grid x:Name="Root" Background="Transparent">
      <StackPanel Orientation="Horizontal" HorizontalAlignment="Right" VerticalAlignment="Top" Margin="0,13,50,0">
        <Button x:Name="LangRu" Style="{StaticResource Chip}" Height="28" Background="Transparent" BorderBrush="Transparent">Русский</Button>
        <Button x:Name="LangEn" Style="{StaticResource Chip}" Height="28" Margin="4,0,0,0" Background="Transparent" BorderBrush="Transparent">English</Button>
      </StackPanel>
      <Button x:Name="Close" Style="{StaticResource Bare}" Width="30" Height="30" HorizontalAlignment="Right" VerticalAlignment="Top" Margin="0,12,12,0" FontSize="12">&#x2715;</Button>

      <StackPanel HorizontalAlignment="Left" VerticalAlignment="Top" Margin="32,34,0,0">
        <Image x:Name="Logo" Height="38" HorizontalAlignment="Left" RenderOptions.BitmapScalingMode="HighQuality"/>
        <TextBlock x:Name="Caption" Margin="2,10,0,0" FontSize="12" Foreground="{StaticResource Dim}"/>
      </StackPanel>

      <StackPanel VerticalAlignment="Bottom" Margin="32,0,32,28">
        <Grid>
          <Grid.ColumnDefinitions>
            <ColumnDefinition Width="*"/>
            <ColumnDefinition Width="10"/>
            <ColumnDefinition Width="104"/>
          </Grid.ColumnDefinitions>
          <Border CornerRadius="10" Background="#E00A0A12" BorderBrush="#1FFFFFFF" BorderThickness="1" Height="38">
            <TextBox x:Name="Folder" Background="Transparent" BorderThickness="0" Foreground="#E6E8EE" CaretBrush="#B79BFF"
                     SelectionBrush="#8A5CFF" FontSize="13" VerticalContentAlignment="Center" Padding="12,0,12,0"/>
          </Border>
          <Button x:Name="Browse" Grid.Column="2" Style="{StaticResource Glass}" Height="38"/>
        </Grid>

        <StackPanel Orientation="Horizontal" Margin="2,16,0,0">
          <CheckBox x:Name="Desktop" Style="{StaticResource Switch}" IsChecked="True"/>
          <CheckBox x:Name="Run" Style="{StaticResource Switch}" IsChecked="True" Margin="28,0,0,0"/>
        </StackPanel>

        <Grid Margin="0,20,0,0">
          <StackPanel VerticalAlignment="Center" Margin="2,0,180,0">
            <TextBlock x:Name="Status" FontSize="12" Foreground="{StaticResource Dim}" TextWrapping="Wrap"/>
            <Grid x:Name="Line" Height="2" Margin="0,8,0,0" Visibility="Hidden">
              <Border CornerRadius="1" Background="#1FFFFFFF"/>
              <Border x:Name="Fill" CornerRadius="1" HorizontalAlignment="Left" Width="0">
                <Border.Background>
                  <LinearGradientBrush StartPoint="0,0" EndPoint="1,0">
                    <GradientStop Color="#8A5CFF" Offset="0"/>
                    <GradientStop Color="#4CC9F0" Offset="1"/>
                  </LinearGradientBrush>
                </Border.Background>
              </Border>
            </Grid>
          </StackPanel>
          <Button x:Name="Install" Style="{StaticResource Primary}" Width="164" Height="44" HorizontalAlignment="Right"/>
        </Grid>
      </StackPanel>
    </Grid>
  </Border>
</Window>
'@

$window = [Windows.Markup.XamlReader]::Load((New-Object System.Xml.XmlNodeReader $xaml))
function Find($name) { $window.FindName($name) }
$folder = Find 'Folder'; $browse = Find 'Browse'; $desktop = Find 'Desktop'; $run = Find 'Run'
$status = Find 'Status'; $line = Find 'Line'; $fill = Find 'Fill'; $install = Find 'Install'; $close = Find 'Close'

$uri = 'file:///' + ($here -replace '\\', '/') + '/'
$window.FontFamily = New-Object Windows.Media.FontFamily(([Uri]$uri), './inter_medium.ttf#Inter Variable Text')
$install.FontFamily = New-Object Windows.Media.FontFamily(([Uri]$uri), './inter_semibold.ttf#Inter Variable Text')
(Find 'Sky').ImageSource = New-Object Windows.Media.Imaging.BitmapImage([Uri](Join-Path $here 'setup-bg.png'))
(Find 'Logo').Source = New-Object Windows.Media.Imaging.BitmapImage([Uri](Join-Path $here 'loading_logo.png'))
$window.Icon = New-Object Windows.Media.Imaging.BitmapImage([Uri](Join-Path $here 'icon.ico'))
(Find 'Caption').Text = "Launcher  ·  $version"
$folder.Text = $target
$langRu = Find 'LangRu'; $langEn = Find 'LangEn'

function Brush($color) { New-Object Windows.Media.SolidColorBrush ([Windows.Media.ColorConverter]::ConvertFromString($color)) }

# every label in the chosen language; the chosen chip is the selected plate, the other is bare text
function Texts {
    $browse.Content = T 'Изменить' 'Change'
    $desktop.Content = T 'Ярлык на рабочем столе' 'Desktop shortcut'
    $run.Content = T 'Запустить' 'Start'
    if ($install.Tag -eq 'close') { $install.Content = T 'Закрыть' 'Close' }
    elseif ($installed) { $install.Content = T 'Обновить' 'Update' }
    else { $install.Content = T 'Установить' 'Install' }
    foreach ($chip in @($langRu, $langEn)) {
        $on = ($chip -eq $langEn) -eq $script:english
        $chip.Background = Brush $(if ($on) { '#F0110F1F' } else { '#00000000' })
        $chip.BorderBrush = Brush $(if ($on) { '#998A5CFF' } else { '#00000000' })
        $chip.Foreground = Brush $(if ($on) { '#FFFFFF' } else { '#A4A8B4' })
    }
}
Texts
$langRu.Add_Click({ $script:english = $false; Texts })
$langEn.Add_Click({ $script:english = $true; Texts })

# the launcher reads its language from its settings file (Java properties: one key=value per line)
function SaveLanguage {
    $value = if ($script:english) { 'en' } else { 'ru' }
    New-Item -ItemType Directory -Path (Split-Path $settings) -Force | Out-Null
    $lines = if (Test-Path $settings) { @(Get-Content $settings | Where-Object { $_ -notmatch '^language=' }) } else { @() }
    Set-Content -Path $settings -Value ($lines + "language=$value") -Encoding Ascii
}

(Find 'Root').Add_MouseLeftButtonDown({ $window.DragMove() })
$close.Add_Click({ $window.Close() })
$browse.Add_Click({
    $dialog = New-Object System.Windows.Forms.FolderBrowserDialog
    if ($dialog.ShowDialog() -eq 'OK') { $folder.Text = Join-Path $dialog.SelectedPath 'Aether Launcher' }
})

function Say($text, $color) {
    $status.Text = $text
    $status.Foreground = New-Object Windows.Media.SolidColorBrush ([Windows.Media.ColorConverter]::ConvertFromString($color))
}

function Shortcut($file, $exe) {
    $s = (New-Object -ComObject WScript.Shell).CreateShortcut($file)
    $s.TargetPath = $exe
    $s.WorkingDirectory = Split-Path $exe
    $s.Description = 'Aether Launcher'
    $s.Save()
}

# the unpacking runs beside the window, which only reads how far it got
$job = [hashtable]::Synchronized(@{ Done = 0; Total = 1; Error = $null; Finished = $false })
$shown = 0.0
$timer = New-Object Windows.Threading.DispatcherTimer
$timer.Interval = [TimeSpan]::FromMilliseconds(16)
$timer.Add_Tick({
    $real = $job.Done / [Math]::Max(1, $job.Total)
    # the line catches up with the real progress over time instead of jumping
    $script:shown += ($real - $script:shown) * 0.18
    $fill.Width = [Math]::Round(($line.ActualWidth) * $script:shown)
    if ($job.Error) { $timer.Stop(); Finish $false; return }
    if ($job.Finished -and $script:shown -gt 0.995) { $timer.Stop(); $fill.Width = $line.ActualWidth; Finish $true }
})

function Finish($ok) {
    if (-not $ok) {
        Say ((T 'Не получилось: ' 'Failed: ') + $job.Error) '#EF6B6B'
        $install.IsEnabled = $true; $browse.IsEnabled = $true; $folder.IsEnabled = $true
        return
    }
    $dir = $folder.Text.Trim()
    $exe = Join-Path $dir 'Aether Launcher.exe'
    Copy-Item (Join-Path $here 'uninstall.ps1') (Join-Path $dir 'uninstall.ps1') -Force
    if ($env:AETHER_SETUP_TEST) { "ok $(if ($script:english) { 'en' } else { 'ru' })" | Out-File (Join-Path $dir 'setup-test.txt'); $window.Close(); return }
    SaveLanguage
    Shortcut (Join-Path ([Environment]::GetFolderPath('Programs')) 'Aether Launcher.lnk') $exe
    if ($desktop.IsChecked) { Shortcut (Join-Path ([Environment]::GetFolderPath('Desktop')) 'Aether Launcher.lnk') $exe }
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
    Say (T 'Готово' 'Done') '#5FE0B8'
    if ($run.IsChecked) {
        Start-Process $exe -WorkingDirectory $dir
        $done = New-Object Windows.Threading.DispatcherTimer
        $done.Interval = [TimeSpan]::FromMilliseconds(700)
        $done.Add_Tick({ $window.Close() })
        $done.Start()
    } else {
        $install.Tag = 'close'
        $install.IsEnabled = $true
        Texts
    }
}

$install.Add_Click({
    if ($install.Tag -eq 'close') { $window.Close(); return }
    $dir = $folder.Text.Trim()
    if ($dir -eq '') { Say (T 'Укажи папку' 'Choose a folder') '#EF6B6B'; return }
    # a launcher or a game started from this folder keeps its files open
    $busy = Get-CimInstance Win32_Process | Where-Object { $_.ExecutablePath -and $_.ExecutablePath.StartsWith($dir, [System.StringComparison]::OrdinalIgnoreCase) }
    if ($busy) { Say (T 'Закрой лаунчер и игру из этой папки' 'Close the launcher and the game started from this folder') '#EF6B6B'; return }
    $install.IsEnabled = $false; $browse.IsEnabled = $false; $folder.IsEnabled = $false; $langRu.IsEnabled = $false; $langEn.IsEnabled = $false
    Say (T 'Распаковка' 'Unpacking') '#A4A8B4'
    $line.Visibility = 'Visible'
    $script:shown = 0.0
    $job.Done = 0; $job.Error = $null; $job.Finished = $false

    $worker = [PowerShell]::Create()
    [void]$worker.AddScript({
        param($zip, $dir, $job)
        try {
            if (Test-Path $dir) {
                # an older copy: only the program's own parts are replaced
                foreach ($part in 'app', 'runtime', 'Aether Launcher.exe', 'Aether Launcher.ico', 'uninstall.ps1') {
                    $old = Join-Path $dir $part
                    if (Test-Path $old) { Remove-Item $old -Recurse -Force }
                }
            } else {
                New-Item -ItemType Directory -Path $dir -Force | Out-Null
            }
            $archive = [System.IO.Compression.ZipFile]::OpenRead($zip)
            try {
                $job.Total = $archive.Entries.Count
                foreach ($entry in $archive.Entries) {
                    $out = Join-Path $dir $entry.FullName
                    if ($entry.FullName.EndsWith('/')) { New-Item -ItemType Directory -Path $out -Force | Out-Null }
                    else {
                        New-Item -ItemType Directory -Path (Split-Path $out) -Force | Out-Null
                        [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $out, $true)
                    }
                    $job.Done++
                }
            } finally { $archive.Dispose() }
            $job.Finished = $true
        } catch { $job.Error = $_.Exception.Message }
    }).AddArgument((Join-Path $here 'app.zip')).AddArgument($dir).AddArgument($job)
    [void]$worker.BeginInvoke()
    $timer.Start()
})

# dev: AETHER_SETUP_TEST=<folder> installs there by itself, without shortcuts, the registry entry or starting anything
if ($env:AETHER_SETUP_TEST) {
    $folder.Text = $env:AETHER_SETUP_TEST
    $desktop.IsChecked = $false
    $run.IsChecked = $false
    $window.Add_ContentRendered({ $install.RaiseEvent((New-Object Windows.RoutedEventArgs([Windows.Controls.Button]::ClickEvent))) })
}

[void]$window.ShowDialog()
