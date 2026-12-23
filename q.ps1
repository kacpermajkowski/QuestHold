# Short, low-output commands for work from the repository root.
param(
    [ValidateSet('help','status','check','read','find','results','test','build','integration','sql','archive','package')]
    [string]$Task='help',
    [string]$Value,
    [string]$From,
    [int]$To
)
$ErrorActionPreference='Stop'
$main='app/src/main/java/app/questhold'
$tests='app/src/test/java/app/questhold'
$migrations='supabase/migrations'

function Resolve-QuestSource([string]$Name) {
    if (!$Name) { throw 'Supply a filename or Kotlin class name' }
    if (Test-Path -LiteralPath $Name -PathType Leaf) { return $Name }
    foreach ($path in "$main/$Name.kt","$tests/$Name.kt","$migrations/$Name.sql") {
        if (Test-Path -LiteralPath $path -PathType Leaf) { return $path }
    }
    throw "Source not found: $Name"
}

function Show-QuestResults {
    $files=Get-ChildItem app/build/test-results/testDebugUnitTest -Filter 'TEST-*.xml' -File
    if (!$files) { throw 'No JVM results. Run .\q test first.' }
    $total=$skipped=$failures=0
    foreach ($file in $files) {
        $suite=([xml](Get-Content -Raw -LiteralPath $file.FullName)).testsuite
        $total+=[int]$suite.tests
        $skipped+=[int]$suite.skipped
        $failures+=([int]$suite.failures + [int]$suite.errors)
        foreach ($case in $suite.SelectNodes('testcase[failure or error]')) {
            Write-Output "FAIL $($suite.name).$($case.name)"
        }
    }
    Write-Output "JVM $($total-$skipped-$failures) passed, $skipped skipped, $failures failed"
    if ($failures) { throw 'JVM failures in latest reports' }
}

Push-Location $PSScriptRoot
try {
    switch ($Task) {
        help {
            '.\q status | check | results | test | integration | build | sql [suite or all] | archive <version>'
            '.\q package <version>   Build, verify signatures, archive and preview the emulator selection'
            '.\q read <file or class> [first line] [last line]'
            '.\q find <regex> [class, file, app, tests or db]'
        }
        status {
            git log -1 --oneline --decorate
            git status --short --branch
            Get-Content -LiteralPath STATUS.md -Encoding UTF8
        }
        check {
            git log -1 --oneline --decorate
            & .\scripts\Dev.ps1 check
        }
        read {
            $path=Resolve-QuestSource $Value
            $line=if ($From) { [int]$From } else { 1 }
            if (!$To) { $To=$line+19 }
            if ($line -lt 1 -or $To -lt $line) { throw 'Invalid line range' }
            Get-Content -LiteralPath $path -TotalCount $To | Select-Object -Skip ($line-1) |
                ForEach-Object { '{0}: {1}' -f $line,$_; $line++ }
        }
        find {
            if (!$Value) { throw 'Supply a search pattern' }
            $path=switch ($From) {
                '' { $main }
                app { $main }
                tests { $tests; 'tests' }
                db { $migrations }
                default { Resolve-QuestSource $From }
            }
            $matchesFound=rg -n --no-heading --max-columns 160 --max-columns-preview -- $Value $path
            if ($LASTEXITCODE -gt 1) { throw 'Search failed' }
            if ($LASTEXITCODE -eq 1) { 'No matches'; return }
            $matchesFound | Select-Object -First 20 | ForEach-Object { $_.Replace("$main\",'').Replace("$migrations\",'').Replace("$tests\",'') }
            if (@($matchesFound).Count -gt 20) { "Showing 20 of $(@($matchesFound).Count) matches" }
        }
        results { Show-QuestResults }
        sql {
            if ($Value -eq 'all') {
                foreach ($suite in 'devices','holds','game','chat','alerts','storage') {
                    Write-Output "Running $suite"
                    & .\scripts\Sql.ps1 $suite
                }
            }
            elseif ($Value) { & .\scripts\Sql.ps1 $Value }
            else { & .\scripts\Sql.ps1 }
        }
        archive { & .\scripts\Dev.ps1 archive $Value }
        package {
            if ($Value -notmatch '^\d+\.\d+\.\d+$') { throw 'Supply a checkpoint version' }
            if (Test-Path "checkpoints/$Value") { throw "Checkpoint $Value already exists" }
            & $PSCommandPath build
            & .\scripts\Dev.ps1 archive $Value
            & .\scripts\Emulators.ps1 -Latest -Single -Preview
        }
        { $_ -in 'test','build','integration' } {
            $log=".tools/$Task.log"
            New-Item -ItemType Directory -Force .tools | Out-Null
            try {
                if ($Task -eq 'integration') { & .\scripts\Integration.ps1 *> $log }
                else { & .\scripts\Dev.ps1 $Task *> $log }
            }
            catch {
                Select-String -Path $log -Pattern '^e:|FAILED|^\* What went wrong:|^> .*failed' |
                    Select-Object -First 10 -ExpandProperty Line
                Get-Content $log -Tail 8
                throw
            }
            $cached=Select-String -Path $log -Pattern ':app:testDebugUnitTest (UP-TO-DATE|FROM-CACHE)' -Quiet
            "Completed $Task. Log: $log"
            if ($cached) { 'Gradle reused JVM results.' }
            Show-QuestResults
        }
    }
} finally { Pop-Location }
