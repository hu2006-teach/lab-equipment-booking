$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$runtimeRoot = Join-Path $env:LOCALAPPDATA 'LabBookingRuntime'
$mysqlHome = Join-Path $runtimeRoot 'mysql-8.4.13-winx64'
$localRoot = Join-Path $projectRoot '.local'
$dataRoot = Join-Path $runtimeRoot 'mysql-data'
$configPath = Join-Path $runtimeRoot 'mysql.ini'
$secretsPath = Join-Path $localRoot 'development-secrets.json'
$initPath = Join-Path $runtimeRoot 'mysql-first-start.sql'
New-Item -ItemType Directory -Force -Path $localRoot | Out-Null
New-Item -ItemType Directory -Force -Path $runtimeRoot | Out-Null
if (!(Test-Path -LiteralPath $mysqlHome)) {
    Copy-Item -LiteralPath (Join-Path $projectRoot '.tools/mysql-8.4.13-winx64') -Destination $runtimeRoot -Recurse
}
if (!(Test-Path -LiteralPath (Join-Path $mysqlHome 'bin/mysqld.exe'))) { throw 'Run scripts/setup-tools.ps1 -IncludeMySql first.' }

if (!(Test-Path -LiteralPath $secretsPath)) {
    function New-LocalPassword {
        $bytes = New-Object byte[] 24
        $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
        return [BitConverter]::ToString($bytes).Replace('-', '')
    }
    @{ rootPassword = New-LocalPassword; appPassword = New-LocalPassword; demoPassword = New-LocalPassword } |
        ConvertTo-Json | Set-Content -LiteralPath $secretsPath -Encoding utf8
}
$secrets = Get-Content -LiteralPath $secretsPath -Raw | ConvertFrom-Json
$mysqlBase = $mysqlHome.Replace('\', '/')
$mysqlData = $dataRoot.Replace('\', '/')
$serverConfig = @"
[mysqld]
basedir="$mysqlBase"
datadir="$mysqlData"
port=3307
bind-address=127.0.0.1
mysqlx=0
skip-name-resolve
character-set-server=utf8mb4
collation-server=utf8mb4_0900_ai_ci
default-time-zone=+08:00
"@
[IO.File]::WriteAllText($configPath, $serverConfig, [Text.UTF8Encoding]::new($false))

if (!(Test-Path -LiteralPath (Join-Path $dataRoot 'mysql'))) {
    & (Join-Path $mysqlHome 'bin/mysqld.exe') "--defaults-file=$configPath" --initialize-insecure
    if ($LASTEXITCODE -ne 0) { throw 'MySQL initialization failed; inspect .local/mysql-data/*.err' }
}

$clientConfig = Join-Path $runtimeRoot 'mysql-client.ini'
$clientConfigText = @"
[client]
host=127.0.0.1
port=3307
user=lab_app
password=$($secrets.appPassword)
protocol=TCP
"@
[IO.File]::WriteAllText($clientConfig, $clientConfigText, [Text.UTF8Encoding]::new($false))

# Only start our own instance; do not stop or overwrite another service using this port.
$listener = Get-NetTCPConnection -LocalPort 3307 -State Listen -ErrorAction SilentlyContinue
if (!$listener) {
    $initSql = @"
ALTER USER 'root'@'localhost' IDENTIFIED BY '$($secrets.rootPassword)';
CREATE DATABASE IF NOT EXISTS lab_booking CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'lab_app'@'127.0.0.1' IDENTIFIED BY '$($secrets.appPassword)';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,INDEX,REFERENCES,ALTER ON lab_booking.* TO 'lab_app'@'127.0.0.1';
"@
    [IO.File]::WriteAllText($initPath, $initSql, [Text.UTF8Encoding]::new($false))
    $mysqlProcess = Start-Process -FilePath (Join-Path $mysqlHome 'bin/mysqld.exe') -ArgumentList @(
        "--defaults-file=`"$configPath`"", "--init-file=`"$initPath`""
    ) -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $localRoot 'mysql.stdout.log') -RedirectStandardError (Join-Path $localRoot 'mysql.stderr.log')
    Set-Content -LiteralPath (Join-Path $localRoot 'mysql.pid') -Value $mysqlProcess.Id
}

$ready = $false
for ($attempt = 0; $attempt -lt 30; $attempt++) {
    & (Join-Path $mysqlHome 'bin/mysql.exe') "--defaults-extra-file=$clientConfig" --connect-timeout=2 --batch --skip-column-names -e 'SELECT VERSION();' 2>$null
    if ($LASTEXITCODE -eq 0) { $ready = $true; break }
    Start-Sleep -Seconds 1
}
if (!$ready) { throw 'MySQL not ready. Check .local logs or whether port 3307 belongs to another instance.' }
if (Test-Path -LiteralPath $initPath) { Remove-Item -LiteralPath $initPath }
Write-Host 'Project MySQL is ready at 127.0.0.1:3307; database: lab_booking.'
Write-Host 'Local credentials are in ignored .local/development-secrets.json. Do not share or commit this file.'
