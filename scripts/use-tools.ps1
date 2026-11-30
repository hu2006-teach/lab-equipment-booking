$projectRoot = Split-Path $PSScriptRoot -Parent
$toolsRoot = Join-Path $projectRoot '.tools'
$env:JAVA_HOME = Join-Path $toolsRoot 'jdk-17'
$nodeFolder = @(Get-ChildItem -LiteralPath $toolsRoot -Directory -Filter 'node-v*-win-x64' | Sort-Object Name -Descending)[0]
if (!$nodeFolder -or !(Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin/java.exe'))) {
    throw 'Run scripts/setup-tools.ps1 first.'
}
$env:PATH = "$env:JAVA_HOME\bin;$(Join-Path $toolsRoot 'apache-maven-3.9.12/bin');$($nodeFolder.FullName);$env:PATH"
Write-Host 'Project JDK 17, Maven and Node.js are active in this PowerShell session.'
