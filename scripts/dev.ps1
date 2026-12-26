param([ValidateSet('start','stop','restart','status','check','build','api')][string]$Action='start')
$ErrorActionPreference='Stop'
$project = Split-Path $PSScriptRoot
$base = Join-Path $project '.local'
Set-Location -LiteralPath $project
$mysql = 'C:\Program Files\MySQL\MySQL Server 8.0\bin'
$redis = (Get-ChildItem -LiteralPath "$base\redis" -Recurse -Filter redis-server.exe | Select-Object -First 1).DirectoryName
$ports = [ordered]@{mysql=3308;redis=6381;backend=8080;frontend=5173}
$jar = 'backend\target\vietfriendly-backend-1.0.0.jar'
function Resolve-LocalJava {
    $cmd = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) { return "$env:JAVA_HOME\bin\java.exe" }
    $jdk = Get-ChildItem "$env:USERPROFILE\.jdks" -Recurse -Depth 3 -Filter java.exe -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($jdk) {
        $env:JAVA_HOME = Split-Path (Split-Path $jdk.FullName)
        $env:PATH = "$(Split-Path $jdk.FullName);$env:PATH"
        return $jdk.FullName
    }
    throw 'Java 17 is not available.'
}
function Get-LocalListener([string]$name) {
    $port = $ports[$name]
    $match = netstat.exe -ano -p tcp | Select-String "^\s*TCP\s+\S+:$port\s+\S+\s+LISTENING\s+(\d+)\s*$" | Select-Object -First 1
    if ($match) { Get-Process -Id $match.Matches[0].Groups[1].Value -ErrorAction SilentlyContinue }
}
function Get-LocalStamp($process) {
    if (!$process) { return $null }
    $ticks = 0
    try {
        if ($process.StartTime) { $ticks = $process.StartTime.ToUniversalTime().Ticks }
    } catch {}
    "$($process.Id) $ticks $($process.ProcessName)"
}
function Test-LocalOwner($name, $process) {
    $file = "$base\$name.owner"
    if (!$process -or !(Test-Path -LiteralPath $file)) { return $false }
    $saved = (Get-Content -LiteralPath $file -First 1).Trim()
    $current = Get-LocalStamp $process
    if ($saved -eq $current) { return $true }
    $savedParts = $saved -split ' '
    $currParts = $current -split ' '
    ($savedParts.Length -eq 3 -and $currParts.Length -eq 3 -and $currParts[1] -eq '0' -and $savedParts[0] -eq $currParts[0] -and $savedParts[2] -eq $currParts[2])
}
function Show-LocalStatus {
    foreach ($name in $ports.Keys) {
        $p = Get-LocalListener $name
        $state = if (!$p) {'stopped'} elseif (Test-LocalOwner $name $p) {"running PID $($p.Id)"} else {'port taken by another process'}
        Write-Host ("{0,-10} {1,5}  {2}" -f $name,$ports[$name],$state)
    }
}
function Stop-LocalService($name) {
    $p = Get-LocalListener $name
    if (!$p) {return}
    if (!(Test-LocalOwner $name $p)) {throw "Port $($ports[$name]) is not managed by this project."}
    Write-Host "Stopping $name"
    if ($name -eq 'mysql') {
        & "$mysql\mysqladmin.exe" "--defaults-file=$base\mysql-admin.ini" shutdown
        if ($LASTEXITCODE) { throw 'MySQL shutdown failed' }
    } elseif ($name -eq 'redis') {
        $env:REDISCLI_AUTH = ((Get-Content "$base\redis-data\redis.conf" | Select-String '^requirepass ').Line -split ' ')[1]
        try { & "$redis\redis-cli.exe" -h 127.0.0.1 -p 6381 shutdown save }
        finally { Remove-Item Env:REDISCLI_AUTH -ErrorAction SilentlyContinue }
    } else {
        Stop-Process -InputObject $p -Force
    }
    if (!$p.WaitForExit(20000)) {throw "$name did not stop in time."}
}
function Start-LocalService($name,$program,$arguments,$dir) {
    $p = Get-LocalListener $name
    if ($p) {
        if (Test-LocalOwner $name $p) { return }
        throw "Port $($ports[$name]) is already in use."
    }
    Write-Host "Starting $name"
    $proc = Start-Process -WindowStyle Hidden -PassThru -FilePath $program -ArgumentList $arguments -WorkingDirectory $dir -RedirectStandardOutput "$base\logs\$name.log" -RedirectStandardError "$base\logs\$name.err.log"
    $until = (Get-Date).AddSeconds(120)
    do {
        Start-Sleep -Milliseconds 750
        if ($proc.HasExited) { throw "$name exited. Check .local\logs\$name.log and $name.err.log." }
        $listener = Get-LocalListener $name
    } until ($listener -or (Get-Date) -gt $until)
    if (!$listener) { throw "$name is not ready. Check .local\logs." }
    # MySQL normally launches a child server with a separate process ID.
    if ($name -eq 'mysql') {
        $pidFile = Get-ChildItem -LiteralPath "$base\mysql" -Filter *.pid | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if (!$pidFile -or $listener.Id -ne [int](Get-Content -LiteralPath $pidFile.FullName -First 1)) { throw 'Unexpected MySQL instance.' }
    } elseif ($listener.Id -ne $proc.Id) { throw "Unexpected listener for $name." }
    Get-LocalStamp $listener | Set-Content "$base\$name.owner" -Encoding Ascii
}
function Build-LocalApi {
    $null = Resolve-LocalJava
    $mvn = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
    if (!$mvn) { $mvn = (Get-ChildItem "$env:USERPROFILE\.m2\wrapper\dists\apache-maven-3.9.9" -Recurse -Filter mvn.cmd | Select-Object -First 1).FullName }
    if (!$mvn) {throw 'Maven 3.9.9 is not available.'}
    Push-Location backend
    try {
        $env:MAVEN_BASEDIR = (Get-Location).Path
        $env:MAVEN_OPTS='-Dfile.encoding=UTF-8 -Duser.language=en'
        $mvnArgs = @('-o', '-B', '-ntp', '-s', "$base\settings.xml", "-Dmaven.repo.local=$env:USERPROFILE\.m2\repository")
        $agent = (Get-ChildItem "$env:USERPROFILE\.m2\repository\net\bytebuddy\byte-buddy-agent" -Recurse -Filter 'byte-buddy-agent-*.jar' -ErrorAction SilentlyContinue | Where-Object { $_.Name -notlike '*-sources.jar' -and $_.Name -notlike '*-javadoc.jar' } | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
        if ($agent) { $mvnArgs += "-DargLine=-javaagent:$agent" }
        $mvnArgs += 'package'
        & $mvn @mvnArgs
        if ($LASTEXITCODE) { throw 'Backend build failed.' }
    } finally { Pop-Location }
}
function Test-LocalApi([int]$port) {
    try { (Invoke-RestMethod -Uri "http://127.0.0.1:$port/api/health" -TimeoutSec 4).service -eq 'vietfriendly-springboot-api' }
    catch { $false }
}
if ($Action -eq 'status') {
    Show-LocalStatus
    foreach ($name in $ports.Keys) {
        if (!(Test-LocalOwner $name (Get-LocalListener $name))) {exit 1}
    }
    if (!(Test-LocalApi 5173)) {exit 1}
    Write-Host 'Proxy /api/health OK'
    exit 0
}
if ($Action -eq 'check') {
    foreach ($name in $ports.Keys) {
        if (!(Test-LocalOwner $name (Get-LocalListener $name))) { throw "Check $name first." }
    }
    & node.exe scripts\check-local.mjs
    exit $LASTEXITCODE
}
if ($Action -in 'stop','restart') {
    foreach ($name in 'frontend','backend','redis','mysql') { Stop-LocalService $name }
    if ($Action -eq 'stop') { return }
}
if ($Action -eq 'build') {
    Build-LocalApi
    & node.exe --test frontend/test/chatSocket.test.js frontend/test/browseCursor.test.js frontend/test/touchGesture.test.js
    if ($LASTEXITCODE) { throw 'Frontend tests failed.' }
    & node.exe frontend\scripts\vite-local.mjs --build
    exit $LASTEXITCODE
}
if ($Action -eq 'api') { Stop-LocalService 'backend' }
if (!(Test-Path $jar)) {Build-LocalApi}
Start-LocalService mysql "$mysql\mysqld.exe" @('--defaults-file=mysql.ini','--console') $base
Start-LocalService redis "$redis\redis-server.exe" @('redis.conf') "$base\redis-data"
if (!(Get-LocalListener 'backend')) {
    Copy-Item -LiteralPath $jar -Destination "$base\api.jar" -Force
}
$javaExe = Resolve-LocalJava
Start-LocalService backend $javaExe @('-Xms64m','-Xmx384m','-Dfile.encoding=UTF-8','-jar','../.local/api.jar','--spring.config.additional-location=file:../.local/application.properties') "$project\backend"
if (!(Test-LocalApi 8080)) { throw 'Backend health check failed.' }
Start-LocalService frontend (Get-Command node.exe).Source @('frontend/scripts/vite-local.mjs') $project
if (!(Test-LocalApi 5173)) { throw 'Vite proxy health check failed.' }
Show-LocalStatus
Write-Host 'VietFriendly ready at http://127.0.0.1:5173/'
