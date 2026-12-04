$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$applet = Join-Path $root 'applet'
$simJar = Join-Path $applet 'lib\jcardsim-3.0.5.jar'

if (-not (Test-Path -LiteralPath $simJar)) {
    throw "Thiếu $simJar. Hãy vào thư mục applet và chạy .\tools\build-jcardsim.ps1 trước."
}

$outDir = Join-Path $PSScriptRoot 'out'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$sources = @(Get-ChildItem (Join-Path $applet 'src\vn\chungcu\smartcard\applet\*.java') -File | ForEach-Object FullName)
$sources += Join-Path $applet 'test\vn\chungcu\smartcard\applet\TestCard.java'
$sources += @(Get-ChildItem (Join-Path $PSScriptRoot 'src') -Recurse -Filter '*.java' -File | ForEach-Object FullName)

javac -encoding UTF-8 -cp $simJar -d $outDir @sources
if ($LASTEXITCODE -ne 0) { throw 'Biên dịch Desktop thất bại.' }

java -cp "$outDir;$simJar" vn.chungcu.desktop.DesktopApp