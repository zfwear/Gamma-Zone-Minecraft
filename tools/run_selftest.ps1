# Offline logic self-test for gammazone (pure ASCII for PowerShell 5.1)
$ErrorActionPreference = 'Stop'
$toolsDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$proj = Split-Path -Parent $toolsDir
$root = Split-Path -Parent $proj
$projName = Split-Path -Leaf $proj
$testOut = Join-Path $proj 'build\selftest-classes'
New-Item -ItemType Directory -Force -Path $testOut | Out-Null

$mcJar = '.minecraft\libraries\net\minecraft\client\1.21.1-20240808.144430\client-1.21.1-20240808.144430-srg.jar'
$neoJar = '.minecraft\libraries\net\neoforged\neoforge\21.1.248\neoforge-21.1.248-universal.jar'
# Put Guava 32 first: .minecraft\libraries also contains an older Guava (20.0) that breaks RegistryAccess init
$guavaJar = '.minecraft\libraries\com\google\guava\guava\32.1.2-jre\guava-32.1.2-jre.jar'
$jarList = @($guavaJar, $mcJar, $neoJar, "$projName\dist\gammazone-1.2.0.jar")
Get-ChildItem (Join-Path $root '.minecraft\libraries') -Recurse -Filter '*.jar' | ForEach-Object {
    $rel = $_.FullName.Substring($root.Length + 1)
    if ($jarList -notcontains $rel) { $jarList += $rel }
}
$cp = $jarList -join ';'

$src = "$projName\tools\selftest\SelfTest.java"
Write-Host 'Compiling SelfTest ...'
$p = Start-Process -FilePath 'javac' -ArgumentList @('-encoding', 'UTF-8', '-proc:none', '-nowarn', '-d', "$projName\build\selftest-classes", '-cp', $cp, $src) -WorkingDirectory $root -NoNewWindow -Wait -PassThru
if ($p.ExitCode -ne 0) { throw 'SelfTest compile failed' }

Write-Host 'Running SelfTest ...'
$runCp = "$projName\build\selftest-classes;$cp"
$p2 = Start-Process -FilePath 'java' -ArgumentList @('-Dfile.encoding=UTF-8', '-cp', $runCp, 'SelfTest') -WorkingDirectory $root -NoNewWindow -Wait -PassThru
if ($p2.ExitCode -ne 0) { throw "SelfTest failed (exit $($p2.ExitCode))" }
