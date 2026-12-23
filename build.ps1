# Gamma Zone (gammazone) build script  --  ASCII only for Windows PowerShell 5.1 safety
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1
# Requires: JDK 21 (javac / jar) on PATH and .minecraft\libraries under the workspace root.
$ErrorActionPreference = 'Stop'

$proj = Split-Path -Parent $MyInvocation.MyCommand.Path
$root = Split-Path -Parent $proj
$projName = Split-Path -Leaf $proj
$buildDir = Join-Path $proj 'build'
$classesDir = Join-Path $buildDir 'classes'
$distDir = Join-Path $proj 'dist'
$version = '1.2.0'
$jarName = "gammazone-$version.jar"

New-Item -ItemType Directory -Force -Path $classesDir, $distDir | Out-Null
# Clean stale outputs so removed/renamed classes and resources never leak into the jar
Get-ChildItem -LiteralPath $classesDir -Recurse -File -ErrorAction SilentlyContinue | Remove-Item -Force

# 1. Compile classpath (relative to workspace root, ASCII only)
$neoJar = '.minecraft\libraries\net\neoforged\neoforge\21.1.248\neoforge-21.1.248-universal.jar'
$mcJar = '.minecraft\libraries\net\minecraft\client\1.21.1-20240808.144430\client-1.21.1-20240808.144430-srg.jar'
foreach ($required in @($neoJar, $mcJar)) {
    if (-not (Test-Path (Join-Path $root $required))) {
        throw "Missing compile dependency: $required"
    }
}
$jarList = New-Object System.Collections.Generic.List[string]
$jarList.Add($neoJar)
$jarList.Add($mcJar)
Get-ChildItem (Join-Path $root '.minecraft\libraries') -Recurse -Filter '*.jar' | ForEach-Object {
    $rel = $_.FullName.Substring($root.Length + 1)
    if (-not $jarList.Contains($rel)) { $jarList.Add($rel) }
}
$cp = $jarList -join ';'

# 2. Source list (relative paths in an argfile)
$srcRoot = Join-Path $proj 'src\main\java'
$sources = @(Get-ChildItem -LiteralPath $srcRoot -Recurse -Filter '*.java' | Sort-Object FullName | ForEach-Object {
    $_.FullName.Substring($root.Length + 1)
})
if ($sources.Count -eq 0) { throw "No java sources found under $srcRoot" }
$argFileRel = "$projName\build\sources.txt"
$argFileAbs = Join-Path $buildDir 'sources.txt'
[System.IO.File]::WriteAllLines($argFileAbs, [string[]]$sources, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "[1/3] Compiling $($sources.Count) Java source files ..."
$errFile = Join-Path $buildDir 'javac.err'
$outFile = Join-Path $buildDir 'javac.out'
$javacArgs = @('-encoding', 'UTF-8', '-proc:none', '-nowarn', '-d', "$projName\build\classes", '-cp', $cp, "@$argFileRel")
$p = Start-Process -FilePath 'javac' -ArgumentList $javacArgs -WorkingDirectory $root -NoNewWindow -Wait -PassThru -RedirectStandardError $errFile -RedirectStandardOutput $outFile
$stdout = Get-Content -LiteralPath $outFile -Raw -ErrorAction SilentlyContinue
$stderr = Get-Content -LiteralPath $errFile -Raw -Encoding UTF8 -ErrorAction SilentlyContinue
if ($stdout) { Write-Host $stdout }
if ($stderr) { Write-Host $stderr }
if ($p.ExitCode -ne 0) { throw "javac failed (exit $($p.ExitCode))" }

# 3. Copy resources and package
Write-Host '[2/3] Copying resources ...'
Copy-Item -Path (Join-Path $proj 'src\main\resources\*') -Destination $classesDir -Recurse -Force

Write-Host '[3/3] Packaging jar ...'
$jarAbs = Join-Path $distDir $jarName
if (Test-Path -LiteralPath $jarAbs) { Remove-Item -LiteralPath $jarAbs -Force }
$jarArgs = @('--create', '--file', "$projName\dist\$jarName", '-C', "$projName\build\classes", '.')
$p2 = Start-Process -FilePath 'jar' -ArgumentList $jarArgs -WorkingDirectory $root -NoNewWindow -Wait -PassThru
if ($p2.ExitCode -ne 0) { throw "jar packaging failed (exit $($p2.ExitCode))" }

Write-Host "Build OK: $jarAbs ($([math]::Round((Get-Item -LiteralPath $jarAbs).Length / 1KB, 1)) KB)"
