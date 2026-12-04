param([switch]$Build, [switch]$OpenBrowser)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'use-tools.ps1')
$projectRoot = Split-Path $PSScriptRoot -Parent
if ($Build) {
    $backendPidPath = Join-Path $projectRoot '.local/backend.pid'
    if (Test-Path -LiteralPath $backendPidPath) {
        $previousPid = [int](Get-Content -LiteralPath $backendPidPath)
        $previousProcess = Get-CimInstance Win32_Process -Filter "ProcessId=$previousPid" -ErrorAction SilentlyContinue
        $expectedJar = Join-Path $projectRoot 'backend/target/lab-booking-0.1.0.jar'
        if ($previousProcess -and $previousProcess.Name -eq 'java.exe' -and $previousProcess.CommandLine.Contains($expectedJar)) {
            Stop-Process -Id $previousPid
        }
    }
    & mvn.cmd -f (Join-Path $projectRoot 'backend/pom.xml') "-Dmaven.repo.local=$projectRoot/.tools/m2" package -B -ntp
    if ($LASTEXITCODE -ne 0) { throw 'Backend build failed.' }
}
& (Join-Path $PSScriptRoot 'start-mysql.ps1')
$secrets = Get-Content -LiteralPath (Join-Path $projectRoot '.local/development-secrets.json') -Raw | ConvertFrom-Json
$env:LAB_DB_PASSWORD = $secrets.appPassword
$env:LAB_DEMO_PASSWORD = $secrets.demoPassword
$env:SPRING_PROFILES_ACTIVE = 'local'
$jar = Join-Path $projectRoot 'backend/target/lab-booking-0.1.0.jar'
if (!(Test-Path -LiteralPath $jar)) { throw 'Run scripts/start-demo.ps1 -Build first.' }
foreach ($service in @(@{name='backend';port=8080},@{name='frontend';port=5173})) {
    if (Get-NetTCPConnection -LocalPort $service.port -State Listen -ErrorAction SilentlyContinue) {
        Write-Host "$($service.port) already occupied; leaving existing process untouched."
        continue
    }
    if ($service.name -eq 'backend') {
        $executable = Join-Path $env:JAVA_HOME 'bin/java.exe'
        $arguments = @('-Dfile.encoding=UTF-8', '-jar', "`"$jar`"")
    } else {
        $executable = (Get-Command node.exe).Source
        $vite = Join-Path $projectRoot 'frontend/node_modules/vite/bin/vite.js'
        if (!(Test-Path -LiteralPath $vite)) { throw 'Install frontend dependencies first.' }
        $arguments = @("`"$vite`"", '--host', '127.0.0.1')
    }
    $workDir = if($service.name -eq 'frontend'){Join-Path $projectRoot 'frontend'}else{$projectRoot}
    $process = Start-Process -FilePath $executable -ArgumentList $arguments -WorkingDirectory $workDir -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $projectRoot ".local/$($service.name).stdout.log") `
        -RedirectStandardError (Join-Path $projectRoot ".local/$($service.name).stderr.log")
    Set-Content -LiteralPath (Join-Path $projectRoot ".local/$($service.name).pid") -Value $process.Id
}
$url = 'http://127.0.0.1:5173'
for ($attempt = 0; $attempt -lt 45; $attempt++) {
    try {
        $page = Invoke-WebRequest "$url/" -UseBasicParsing -TimeoutSec 2 -ErrorAction Stop
        $health = Invoke-RestMethod "$url/api/health" -TimeoutSec 2 -ErrorAction Stop
        if ($page.Content -match 'LabSpace' -and $health.status -eq 'UP') {
            Write-Host "Ready: $url"
            if ($OpenBrowser) { Start-Process $url }
            return
        }
    } catch { }
    Start-Sleep -Seconds 1
}
throw "LabSpace did not become ready at $url. Check ports 5173 and 8080 and the logs in $projectRoot\.local."
