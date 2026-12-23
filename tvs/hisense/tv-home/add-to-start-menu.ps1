# Adds "TV Wallpapers" to the Start menu. Run it again if this folder moves. Undo: delete the shortcut it names.
$link = "$([Environment]::GetFolderPath('Programs'))\TV Wallpapers.lnk"
$s = (New-Object -ComObject WScript.Shell).CreateShortcut($link)
$s.TargetPath = (Get-Command pythonw.exe).Source
$s.Arguments = "`"$PSScriptRoot\manage.py`""
$s.WorkingDirectory = $PSScriptRoot
$s.IconLocation = "$PSScriptRoot\icon.ico"
$s.Description = 'Choose wallpapers and send them to the TV'
$s.Save()
"$link -> $($s.TargetPath) $($s.Arguments)"
