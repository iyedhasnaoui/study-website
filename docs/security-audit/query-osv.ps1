param([string]$EvidenceDirectory = $PSScriptRoot)
$ErrorActionPreference = 'Stop'
$auditDirectory = $EvidenceDirectory
$inventory = Get-Content -LiteralPath (Join-Path $auditDirectory 'java-runtime-dependencies.json') -Raw | ConvertFrom-Json
$queries = @($inventory | ForEach-Object {
    @{ package = @{ ecosystem = 'Maven'; name = ($_.group + ':' + $_.name) }; version = $_.version }
})
$body = @{ queries = $queries } | ConvertTo-Json -Depth 8 -Compress
$response = Invoke-RestMethod -Uri 'https://api.osv.dev/v1/querybatch' -Method Post -ContentType 'application/json' -Body $body -TimeoutSec 45
$response | ConvertTo-Json -Depth 30 | Set-Content -LiteralPath (Join-Path $auditDirectory 'java-osv-batch.json') -Encoding utf8
$matches = @()
for ($auditIndex = 0; $auditIndex -lt $inventory.Count; $auditIndex++) {
    foreach ($vulnerability in @($response.results[$auditIndex].vulns)) {
        if ($null -eq $vulnerability) { continue }
        $matches += [PSCustomObject]@{
            package = ($inventory[$auditIndex].group + ':' + $inventory[$auditIndex].name)
            version = $inventory[$auditIndex].version
            advisory = $vulnerability.id
        }
    }
}
$summary = [PSCustomObject]@{
    packagesQueried = $inventory.Count
    matches = @($matches)
}
$summary | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $auditDirectory 'java-osv-summary.json') -Encoding utf8
$summary | ConvertTo-Json -Depth 8
