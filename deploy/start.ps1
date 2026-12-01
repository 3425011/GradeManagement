# =====================================================================
#  一键部署启动脚本 start.ps1
#  用法：
#    pwsh -File deploy\start.ps1
#    pwsh -File deploy\start.ps1 -TomcatHome D:\apache-tomcat-9.0.98\apache-tomcat-9.0.98 -Port 8080
#  做的事：校验环境 → 处理端口占用 → 清理旧部署 → 拷贝 WAR → 启动
#          → 轮询 /health 直到就绪 → 失败时打印日志尾部并返回非 0
# =====================================================================
param(
    [string]$TomcatHome = "D:\apache-tomcat-9.0.98\apache-tomcat-9.0.98",
    [string]$War = "",
    [int]$Port = 8080,
    [string]$Context = "grade-management",
    [int]$TimeoutSec = 120
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$projectDir = Split-Path -Parent $scriptDir
if ([string]::IsNullOrWhiteSpace($War)) { $War = Join-Path $projectDir "target\grade-management.war" }

function Write-Step([string]$msg) { Write-Host "[start] $msg" -ForegroundColor Cyan }
function Write-Ok([string]$msg)   { Write-Host "[ ok  ] $msg" -ForegroundColor Green }
function Write-Warn2([string]$msg){ Write-Host "[warn ] $msg" -ForegroundColor Yellow }
function Write-Err([string]$msg)  { Write-Host "[fail] $msg" -ForegroundColor Red }

function Get-ListenerPid([int]$p) {
    $c = Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue
    if ($c) { return ($c | Select-Object -First 1).OwningProcess }
    return $null
}

function Show-LogTail([string]$dir, [int]$lines = 40) {
    $log = Get-ChildItem (Join-Path $dir "logs") -Filter "catalina.*.log" -ErrorAction SilentlyContinue |
           Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($log) {
        Write-Host "`n---- $($log.Name) 尾部 $lines 行 ----" -ForegroundColor DarkGray
        Get-Content $log.FullName -Tail $lines | ForEach-Object { Write-Host $_ }
        Write-Host "---- 日志结束 ----`n" -ForegroundColor DarkGray
    } else {
        Write-Warn2 "未找到 catalina 日志，请手动查看 $dir\logs"
    }
}

# ---------- 1. 环境校验 ----------
Write-Step "检查部署环境"
if (-not (Test-Path $TomcatHome)) {
    Write-Err "Tomcat 目录不存在：$TomcatHome"
    exit 1
}
if (-not (Test-Path (Join-Path $TomcatHome "bin\catalina.bat"))) {
    Write-Err "不是有效的 Tomcat 目录（缺 bin\catalina.bat）：$TomcatHome"
    exit 1
}
if (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = "D:\JAVA21"
    Write-Warn2 "未检测到 JAVA_HOME，已临时使用 $env:JAVA_HOME"
}
if (-not (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
    Write-Err "JAVA_HOME 无效：$env:JAVA_HOME"
    exit 1
}
if (-not (Test-Path $War)) {
    Write-Err "WAR 不存在：$War（先执行 mvn clean package -DskipTests）"
    exit 1
}
$warSize = [math]::Round((Get-Item $War).Length / 1MB, 2)
Write-Ok "JAVA_HOME=$env:JAVA_HOME"
Write-Ok "WAR=$War ($warSize MB)"

# 外部配置检查：conf\grade.properties 存在则用外部配置，否则回落到 WAR 内配置
$extConf = Join-Path $TomcatHome "conf\grade.properties"
if (Test-Path $extConf) {
    Write-Ok "外部配置：$extConf（优先于 WAR 内配置）"
} else {
    Write-Warn2 "未找到 $extConf，将使用 WAR 内的 classpath:db.properties"
}

# ---------- 2. 端口占用处理 ----------
$owner = Get-ListenerPid $Port
if ($owner) {
    Write-Warn2 "端口 $Port 已被 PID $owner 占用，尝试停掉旧实例"
    & (Join-Path $TomcatHome "bin\shutdown.bat") | Out-Null
    foreach ($i in 1..15) {
        Start-Sleep -Seconds 1
        if (-not (Get-ListenerPid $Port)) { break }
    }
    if (Get-ListenerPid $Port) {
        $owner2 = Get-ListenerPid $Port
        Write-Warn2 "shutdown 未释放端口，强制结束 PID $owner2"
        Stop-Process -Id $owner2 -Force -ErrorAction SilentlyContinue
        Start-Sleep -Seconds 2
    }
    if (Get-ListenerPid $Port) {
        Write-Err "端口 $Port 仍被占用，请手动处理：netstat -ano | findstr :$Port"
        exit 1
    }
    Write-Ok "端口 $Port 已释放"
}

# ---------- 3. 清理旧部署 ----------
Write-Step "清理旧部署"
$webapps = Join-Path $TomcatHome "webapps"
$oldWar = Join-Path $webapps "$Context.war"
$oldDir = Join-Path $webapps $Context
$workDir = Join-Path $TomcatHome "work\Catalina\localhost\$Context"
if (Test-Path $oldWar) {
    $bak = "$oldWar.bak"
    Remove-Item $bak -Force -ErrorAction SilentlyContinue
    Move-Item $oldWar $bak -Force
    Write-Ok "旧 WAR 备份为 $Context.war.bak"
}
foreach ($d in @($oldDir, $workDir)) {
    if (Test-Path $d) { Remove-Item $d -Recurse -Force; Write-Ok "已删除 $d" }
}

# ---------- 4. 拷贝并启动 ----------
Write-Step "拷贝 WAR 并启动 Tomcat"
Copy-Item $War $oldWar -Force
Write-Ok "已拷贝到 $oldWar"

$startedAt = Get-Date
Start-Process -FilePath (Join-Path $TomcatHome "bin\startup.bat") `
              -WorkingDirectory $TomcatHome -WindowStyle Hidden
Write-Ok "startup.bat 已执行，等待应用就绪（最长 $TimeoutSec 秒）"

# ---------- 5. 轮询健康检查 ----------
$healthUrl = "http://localhost:$Port/$Context/health"
$ready = $false
$lastErr = ""
$deadline = (Get-Date).AddSeconds($TimeoutSec)
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 2
    try {
        $r = Invoke-WebRequest -Uri $healthUrl -TimeoutSec 3 -UseBasicParsing
        if ($r.StatusCode -eq 200) { $ready = $true; break }
    } catch {
        $resp = $_.Exception.Response
        if ($resp -and $resp.StatusCode.value__ -eq 503) {
            # 服务起来了但数据库不通：立刻失败，不再等满超时
            $lastErr = "health 返回 503（数据库不可用）"
            break
        }
        $lastErr = $_.Exception.Message
    }
}

$elapsed = [math]::Round(((Get-Date) - $startedAt).TotalSeconds, 1)
if ($ready) {
    Write-Ok "部署成功，用时 $elapsed 秒"
    Write-Host ""
    (Invoke-WebRequest -Uri $healthUrl -TimeoutSec 5 -UseBasicParsing).Content
    Write-Host ""
    Write-Ok "访问地址：http://localhost:$Port/$Context/"
    exit 0
}

Write-Err "部署失败（$elapsed 秒）：$lastErr"
Show-LogTail $TomcatHome 40
exit 1
