param([switch]$IncludeMySql, [switch]$SkipJdk)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$toolsRoot = Join-Path $projectRoot '.tools'
$downloads = Join-Path $toolsRoot 'downloads'
New-Item -ItemType Directory -Force -Path $downloads | Out-Null

function Get-VerifiedArchive {
    param([string]$Uri, [string]$FileName, [string]$Checksum, [string]$Algorithm)
    $archive = Join-Path $downloads $FileName
    if (!(Test-Path -LiteralPath $archive) -or (Get-FileHash -LiteralPath $archive -Algorithm $Algorithm).Hash -ne $Checksum) {
        Write-Host "Downloading $FileName"
        & curl.exe --ipv4 --fail --silent --show-error --location --retry 3 --connect-timeout 30 --max-time 300 --output $archive $Uri
        if ($LASTEXITCODE -ne 0) { throw "Download failed: $FileName" }
    }
    if ((Get-FileHash -LiteralPath $archive -Algorithm $Algorithm).Hash -ne $Checksum) { throw "Checksum mismatch: $FileName" }
    return $archive
}

if (!$SkipJdk) {
$jdkUri = 'https://download.visualstudio.microsoft.com/download/pr/1f2b3c02-2145-4a46-a595-f6d249a7c3fe/e00c46bbf94ca5c5e1da9f363f4d5edc/microsoft-jdk-17.0.21.0.2-windows-x64.zip'
$jdkChecksum = '49154292866386b2f4f09a3ecf3be07ab80a419149c84ec1d4419b9eec9e4b64'
$jdkArchive = Get-VerifiedArchive $jdkUri 'microsoft-jdk-17-windows-x64.zip' $jdkChecksum 'SHA256'
if (!(Test-Path -LiteralPath (Join-Path $toolsRoot 'jdk-17/bin/java.exe'))) {
    Expand-Archive -LiteralPath $jdkArchive -DestinationPath (Join-Path $toolsRoot 'jdk-17-extract') -Force
    $jdkFolder = @(Get-ChildItem -LiteralPath (Join-Path $toolsRoot 'jdk-17-extract') -Directory)[0]
    Rename-Item -LiteralPath $jdkFolder.FullName -NewName 'jdk-17'
    Move-Item -LiteralPath (Join-Path $jdkFolder.Parent.FullName 'jdk-17') -Destination $toolsRoot
}
}

$mavenName = 'apache-maven-3.9.12-bin.zip'
$mavenUri = "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.12/$mavenName"
$mavenHash = ((Invoke-WebRequest "$mavenUri.sha512").Content -split '\s+')[0].Trim()
$mavenArchive = Get-VerifiedArchive $mavenUri $mavenName $mavenHash 'SHA512'
if (!(Test-Path -LiteralPath (Join-Path $toolsRoot 'apache-maven-3.9.12/bin/mvn.cmd'))) {
    Expand-Archive -LiteralPath $mavenArchive -DestinationPath $toolsRoot -Force
}

$nodeBase = 'https://nodejs.org/dist/latest-v22.x'
$nodeSums = (Invoke-WebRequest "$nodeBase/SHASUMS256.txt").Content
$nodeMatch = [regex]::Match($nodeSums, '(?m)^([a-f0-9]{64})\s+(node-v[\d.]+-win-x64\.zip)\s*$')
if (!$nodeMatch.Success) { throw 'Cannot resolve Node.js Windows checksum' }
$nodeName = $nodeMatch.Groups[2].Value
$nodeArchive = Get-VerifiedArchive "$nodeBase/$nodeName" $nodeName $nodeMatch.Groups[1].Value 'SHA256'
$nodeFolder = $nodeName -replace '\.zip$', ''
if (!(Test-Path -LiteralPath (Join-Path $toolsRoot "$nodeFolder/node.exe"))) {
    Expand-Archive -LiteralPath $nodeArchive -DestinationPath $toolsRoot -Force
}

if ($IncludeMySql) {
    $mysqlName = 'mysql-8.4.13-winx64.zip'
    $mysqlArchive = Get-VerifiedArchive "https://cdn.mysql.com/Downloads/MySQL-8.4/$mysqlName" $mysqlName '7b94489d5524dea9b27097068bea25a8' 'MD5'
    if (!(Test-Path -LiteralPath (Join-Path $toolsRoot 'mysql-8.4.13-winx64/bin/mysqld.exe'))) {
        Expand-Archive -LiteralPath $mysqlArchive -DestinationPath $toolsRoot -Force
    }
}

if ($SkipJdk) { return }
. (Join-Path $PSScriptRoot 'use-tools.ps1')
& java -version
& mvn.cmd --version
& node --version
& npm.cmd --version
