# The page sleeps while the window is hidden, and comes back.
$ErrorActionPreference = 'Stop'
$exe = 'C:\Program Files\Neko v2ray\Neko.exe'
Start-Process $exe '-quit' -Wait
Start-Sleep 2

function Tree {
  $all = Get-CimInstance Win32_Process
  $ids = @(($all | Where-Object ExecutablePath -eq $exe).ProcessId)
  for ($i = 0; $i -lt 3; $i++) { $ids += @(($all | Where-Object { $ids -contains $_.ParentProcessId }).ProcessId) }
  Get-Process -Id ($ids | Where-Object { $_ } | Sort-Object -Unique) -ErrorAction SilentlyContinue
}
function Measure-Tree($name) {
  $before = (Tree | Measure-Object CPU -Sum).Sum
  Start-Sleep 5
  $tree = Tree
  $cpu = ($tree | Measure-Object CPU -Sum).Sum - $before
  $mb = [math]::Round(($tree | Measure-Object WorkingSet64 -Sum).Sum / 1MB)
  Write-Host ("{0}: {1} processes, {2} MB, {3:n2} s of CPU in 5 s" -f $name, @($tree).Count, $mb, $cpu)
  foreach ($p in $tree) { Write-Host ('   {0} {1} MB, private {2} MB' -f $p.Name, [math]::Round($p.WorkingSet64 / 1MB), [math]::Round($p.PrivateMemorySize64 / 1MB)) }
  $mb
}
function Window { [bool](Get-Process Neko | Where-Object { $_.MainWindowHandle -ne 0 }) }

Start-Process $exe
Start-Sleep 8
$open = Measure-Tree 'open'
[void](Get-Process Neko).CloseMainWindow()
Start-Sleep 12
if (Window) { throw 'the window is still there' }
$asleep = Measure-Tree 'hidden'
Start-Process $exe
Start-Sleep 4
if (-not (Window)) { throw 'the window did not come back' }
if (-not (Get-Process Neko).Responding) { throw 'the window hangs' }
[void](Measure-Tree 'open again')
if ($asleep -ge $open) { throw "hiding saved nothing: $open MB, $asleep MB" }
Start-Process $exe '-quit' -Wait
