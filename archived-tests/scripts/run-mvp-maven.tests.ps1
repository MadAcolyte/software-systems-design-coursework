# Regression for native stderr handling in Windows PowerShell 5.1; no providers or database.
$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot)
$tokens = $null
$parseErrors = $null
$ast = [Management.Automation.Language.Parser]::ParseFile((Join-Path $root 'run-mvp.ps1'), [ref]$tokens, [ref]$parseErrors)
if ($parseErrors.Count) { throw "Launcher syntax errors: $parseErrors" }
$helper = $ast.Find({ param($node)
    $node -is [Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -eq 'Invoke-MvpMaven'
}, $true)
if (-not $helper) { throw 'Maven helper missing.' }
. ([scriptblock]::Create($helper.Extent.Text))
$fixture = Join-Path $root ('target/maven stderr fixture ' + [Guid]::NewGuid().ToString('N'))
$logDirectory = Join-Path $fixture 'logs with spaces'
$null = New-Item -ItemType Directory -Path $logDirectory -Force
@'
@echo off
echo build-output
echo test-warning 1>&2
echo %~2
exit /b %1
'@ | Set-Content (Join-Path $fixture 'mvnw.cmd') -Encoding ASCII
Push-Location $fixture
try {
    foreach ($expected in @(0, 37)) {
        $actual = Invoke-MvpMaven @([string]$expected, 'argument with spaces') "$expected.log"
        if ($actual -ne $expected) { throw "Maven returned $actual, expected $expected." }
        if ($ErrorActionPreference -ne 'Stop') { throw 'Error preference was not restored.' }
        $log = Get-Content (Join-Path $logDirectory "$expected.log") -Raw
        foreach ($text in @('build-output', 'test-warning', 'argument with spaces')) {
            if (-not $log.Contains($text)) { throw "Missing '$text' in Maven log." }
        }
        Write-Host "PASS stderr is logged and exit $expected is preserved"
    }
} finally {
    Pop-Location
}
Write-Host "Regression fixture retained for inspection: $fixture"
