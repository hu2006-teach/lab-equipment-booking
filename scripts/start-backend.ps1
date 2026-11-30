$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'use-tools.ps1')
$projectRoot = Split-Path $PSScriptRoot -Parent
$secretsPath = Join-Path $projectRoot '.local/development-secrets.json'
if (!(Test-Path -LiteralPath $secretsPath)) { throw 'Run scripts/start-mysql.ps1 first.' }
$secrets = Get-Content -LiteralPath $secretsPath -Raw | ConvertFrom-Json
$env:LAB_DB_PASSWORD = $secrets.appPassword
$env:LAB_DEMO_PASSWORD = $secrets.demoPassword
$env:SPRING_PROFILES_ACTIVE = 'local'
Push-Location (Join-Path $projectRoot 'backend')
try {
    & mvn.cmd "-Dmaven.repo.local=$projectRoot/.tools/m2" spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw 'Backend failed; inspect the Maven output.' }
} finally { Pop-Location }
