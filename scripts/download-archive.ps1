param(
    [Parameter(Mandatory)][string]$Uri,
    [Parameter(Mandatory)][string]$Destination,
    [Parameter(Mandatory)][long]$Length,
    [int]$Connections = 12,
    [long]$Offset = 0
)
$ErrorActionPreference = 'Stop'
$partRoot = "$Destination.parts"
New-Item -ItemType Directory -Force -Path $partRoot | Out-Null
$partSize = [long][Math]::Ceiling($Length / [double]$Connections)
$parts = @(0..($Connections - 1) | ForEach-Object -Parallel {
    $index = $_
    $size = $using:partSize
    $total = $using:Length
    $offsetValue = $using:Offset
    $start = $index * $size + $offsetValue
    $end = [Math]::Min($start + $size - 1, $total + $offsetValue - 1)
    $path = Join-Path $using:partRoot "$index.part"
    $expected = $end - $start + 1
    if (!(Test-Path -LiteralPath $path) -or (Get-Item -LiteralPath $path).Length -ne $expected) {
        & curl.exe --ipv4 --fail --silent --show-error --location --retry 2 --connect-timeout 20 --max-time 240 --range "$start-$end" --output $path $using:Uri
        if ($LASTEXITCODE -ne 0) { throw "Part $index failed" }
    }
    if ((Get-Item -LiteralPath $path).Length -ne $expected) { throw "Invalid part length: $index" }
    Write-Host "Downloaded part $($index + 1)/$using:Connections"
    [PSCustomObject]@{ Index = $index; Path = $path }
} -ThrottleLimit $Connections)
if ($parts.Count -ne $Connections) { throw 'Missing download parts' }
$output = [System.IO.File]::Create($Destination)
try {
    foreach ($part in ($parts | Sort-Object Index)) {
        $inputStream = [System.IO.File]::OpenRead($part.Path)
        try { $inputStream.CopyTo($output) } finally { $inputStream.Dispose() }
    }
} finally { $output.Dispose() }
Write-Host 'Download assembled; caller must verify the official checksum before extracting.'
