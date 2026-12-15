# Windows equivalent of run-jmeter.sh.
#   .\perf\jmeter\run-jmeter.ps1 -Scenario detail -Label cache-on
param(
    [Parameter(Mandatory)][ValidateSet('auth', 'listing', 'search', 'detail', 'cart', 'order', 'mixed')][string]$Scenario,
    [Parameter(Mandatory)][string]$Label,
    [int[]]$Users = @(100, 300, 500, 800),
    [int]$RampUp = 30,
    [int]$Duration = 120,
    [string]$TargetHost = 'localhost',
    [int]$Port = 8080,
    [string]$JMeter = 'jmeter.bat'
)
$ErrorActionPreference = 'Stop'
$dir = $PSScriptRoot
New-Item -ItemType Directory -Force (Join-Path $dir 'results') | Out-Null

foreach ($u in $Users) {
    $out = Join-Path $dir "results\$Label-$Scenario-$u"
    if (Test-Path $out) { Remove-Item -Recurse -Force $out }
    if (Test-Path "$out.jtl") { Remove-Item -Force "$out.jtl" }
    & $JMeter -n -t (Join-Path $dir 'shopsphere-load-test.jmx') `
        "-J$Scenario.threads=$u" "-Jrampup=$RampUp" "-Jduration=$Duration" "-Jhost=$TargetHost" "-Jport=$Port" `
        -l "$out.jtl" -e -o $out
    if ($LASTEXITCODE -ne 0) { throw "JMeter exited with $LASTEXITCODE" }
    Write-Host "Report: $out\index.html"
    Start-Sleep -Seconds 15
}
