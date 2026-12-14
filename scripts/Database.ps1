param(
    [Parameter(Mandatory)][ValidatePattern('^\d{12}_[a-z0-9_]+$')][string]$Migration,
    [switch]$Apply
)
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
try {
    $project='jsogifnzqdhdosttqufw'
    if((Get-Content supabase/.temp/project-ref -Raw).Trim() -ne $project){throw 'Unexpected Supabase project'}
    $cli="$HOME/.bun/bin/supabase.exe"
    if(!(Test-Path $cli)){ $cli=(Get-Command supabase -CommandType Application).Source }
    $preview=& $cli db push --remote --dry-run
    if($LASTEXITCODE){throw 'Supabase preview failed'}
    $result=($preview | Where-Object { $_ -match '^\{' } | Select-Object -Last 1) | ConvertFrom-Json
    if($result.target.project_ref -ne $project -or $result.dryRun -ne $true){throw 'Could not verify target'}
    if($result.upToDate){'Database is current';return}
    if($result.migrations.Count -ne 1 -or $result.migrations[0] -ne "$Migration.sql"){
        throw "Unexpected pending migrations: $($result.migrations -join ', ')"
    }
    "Verified $Migration on $($result.target.project_name)"
    if($Apply){
        & $cli db push --remote --yes
        if($LASTEXITCODE){throw 'Supabase migration failed'}
    }
} finally { Pop-Location }
