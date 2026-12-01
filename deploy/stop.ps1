# =====================================================================
#  停止脚本 stop.ps1
#  用法：pwsh -File deploy\stop.ps1
#  先走 shutdown.bat（优雅停止），15 秒未释放端口则强制结束监听进程
# =====================================================================
param(
    [string]$TomcatHome = "D:\apache-tomcat-9.0.98\apache-tomcat-9.0.98",
    [int]$Port = 8080
)

$ErrorActionPreference = "Stop"

function Get-ListenerPid([int]$p) {
    $c = Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue
    if ($c) { return ($c | Select-Object -First 1).OwningProcess }
    return $null
}

$owner = Get-ListenerPid $Port
if (-not $owner) {
    Write-Host "[ ok  ] 端口 $Port 未被占用，无需停止" -ForegroundColor Green
    exit 0
}

Write-Host "[stop] 端口 $Port 由 PID $owner 占用，执行 shutdown.bat" -ForegroundColor Cyan
& (Join-Path $TomcatHome "bin\shutdown.bat") | Out-Null

foreach ($i in 1..15) {
    Start-Sleep -Seconds 1
    if (-not (Get-ListenerPid $Port)) { break }
}

if (Get-ListenerPid $Port) {
    $owner2 = Get-ListenerPid $Port
    Write-Host "[warn ] 优雅停止超时，强制结束 PID $owner2" -ForegroundColor Yellow
    Stop-Process -Id $owner2 -Force -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 2
}

if (Get-ListenerPid $Port) {
    Write-Host "[fail] 端口 $Port 仍被占用" -ForegroundColor Red
    exit 1
}
Write-Host "[ ok  ] 已停止，端口 $Port 已释放" -ForegroundColor Green
