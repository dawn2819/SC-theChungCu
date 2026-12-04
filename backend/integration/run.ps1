param(
    [Parameter(Mandatory)] [string] $AppletDir,
    [string] $ApiBase = 'http://localhost:8080/api/v1'
)
$ErrorActionPreference = 'Stop'
$backend = Split-Path -Parent $PSScriptRoot
$applet = (Resolve-Path -LiteralPath $AppletDir).Path
$simJar = Join-Path $applet 'lib/jcardsim-3.0.5.jar'
if (-not (Test-Path -LiteralPath $simJar)) {
    throw "Thiếu $simJar. Dựng thư viện bằng tools/build-jcardsim.ps1 trong thư mục applet."
}
$javaBin = Join-Path $env:JAVA_HOME 'bin'
$outDir = Join-Path $backend 'target/applet-integration'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$depsFile = Join-Path $outDir 'jackson-classpath.txt'
& (Join-Path $backend 'mvnw.cmd') -q -f (Join-Path $backend 'pom.xml') dependency:build-classpath '-DincludeGroupIds=com.fasterxml.jackson.core' "-Dmdep.outputFile=$depsFile"
if ($LASTEXITCODE -ne 0) { throw 'Không đọc được classpath Jackson từ backend.' }
$classPath = $simJar + ';' + (Get-Content -LiteralPath $depsFile -Raw).Trim()
$sources = @(Get-ChildItem (Join-Path $applet 'src/vn/chungcu/smartcard/applet/*.java') -File | ForEach-Object FullName)
$sources += Join-Path $applet 'test/vn/chungcu/smartcard/applet/TestCard.java'
$sources += Join-Path $PSScriptRoot 'AppletBackendDemo.java'
& (Join-Path $javaBin 'javac.exe') -encoding UTF-8 -cp $classPath -d $outDir @sources
if ($LASTEXITCODE -ne 0) { throw 'Biên dịch trình chạy tích hợp thất bại.' }
& (Join-Path $javaBin 'java.exe') -cp "$outDir;$classPath" vn.chungcu.smartcard.applet.AppletBackendDemo $ApiBase
if ($LASTEXITCODE -ne 0) { throw 'Kiểm tra tích hợp applet và backend thất bại.' }
