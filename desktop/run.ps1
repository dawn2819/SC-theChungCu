param([ValidateSet('', 'gate', 'desk')][string]$App = '', [switch]$BuildOnly)
$ErrorActionPreference = 'Stop'

# Làm việc bằng đường dẫn tương đối: javac không đọc được đường dẫn tuyệt đối có dấu tiếng Việt.
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
$simJar = 'applet\lib\jcardsim-3.0.5.jar'
$fxLib = 'desktop\lib'
$outDir = 'desktop\out'

if (-not (Test-Path -LiteralPath $simJar)) {
    throw "Thiếu $simJar. Hãy vào thư mục applet và chạy .\tools\build-jcardsim.ps1 trước."
}
if (-not (Test-Path -Path "$fxLib\javafx-controls-*.jar")) {
    throw 'Thiếu JavaFX. Hãy chạy .\desktop\tai-javafx.ps1 trước.'
}

if (Test-Path -LiteralPath $outDir) { Remove-Item -LiteralPath $outDir -Recurse -Force }
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$sources = @(Get-ChildItem 'applet\src\vn\chungcu\smartcard\applet\*.java' -File | Resolve-Path -Relative)
$sources += 'applet\test\vn\chungcu\smartcard\applet\TestCard.java'
$sources += @(Get-ChildItem 'desktop\src' -Recurse -Filter '*.java' -File | Resolve-Path -Relative)

javac -encoding UTF-8 -cp $simJar --module-path $fxLib --add-modules javafx.controls -d $outDir @sources
if ($LASTEXITCODE -ne 0) { throw 'Biên dịch Desktop thất bại.' }
Copy-Item -LiteralPath 'desktop\src\vn\chungcu\desktop\ui\app.css' -Destination "$outDir\vn\chungcu\desktop\ui"

if ($BuildOnly) { return }
$appArgs = @($App | Where-Object { $_ })
java --module-path $fxLib --add-modules javafx.controls -cp "$outDir;$simJar" vn.chungcu.desktop.ui.DesktopApp @appArgs
