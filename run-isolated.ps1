$ErrorActionPreference='Stop'
Set-Location "$PSScriptRoot/qa-server"
if(!(Select-String '^server-ip=127.0.0.1$' server.properties) -or !(Select-String '^server-port=25975$' server.properties)){throw 'QA binding mismatch'}
if(!(Select-String '^  address: 127.0.0.1$' plugins/Geyser-Spigot/config.yml)){throw 'QA binding mismatch'}
$p=[Diagnostics.Process]::new()
$p.StartInfo.FileName=(Get-Command java).Source
$p.StartInfo.Arguments='-Xms512M -Xmx3G -XX:ActiveProcessorCount=4 -Dfile.encoding=UTF-8 -Dterminal.jline=false -Dterminal.ansi=false -jar server.jar nogui'
$p.StartInfo.UseShellExecute=$false
$p.StartInfo.WorkingDirectory=(Get-Location).Path
$p.StartInfo.CreateNoWindow=$true
$p.StartInfo.RedirectStandardInput=$true
$p.StartInfo.RedirectStandardOutput=$true
$p.StartInfo.RedirectStandardError=$true
if(!$p.Start()){throw 'start failed'}
$output=$p.StandardOutput.ReadToEndAsync()
$err=$p.StandardError.ReadToEndAsync()
$stop="stop-$($p.Id)"
$p.Id|Set-Content qa.pid
try {
 $end=(Get-Date).AddMinutes(45)
 while(!$p.WaitForExit(500) -and !(Test-Path $stop) -and (Get-Date) -lt $end){}
}finally{
 if(!$p.HasExited){$p.StandardInput.WriteLine('stop');$p.WaitForExit()}
 $output.Result |Set-Content "qa-$($p.Id).log"
 $err.Result|Set-Content "qa-$($p.Id).err"
 Write-Output "QA stop $($p.Id) $($p.ExitCode)"
}
