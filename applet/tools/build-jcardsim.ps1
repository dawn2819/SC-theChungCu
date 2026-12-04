# Dung jCardSim 3.0.5 (ho tro ECDSA-SHA256, P-256) thanh mot tep jar duy nhat: applet\lib\jcardsim-3.0.5.jar
# jCardSim 3.x khong co tren Maven Central nen phai bien dich tu ma nguon.
# Can: JDK 17+ va git trong PATH. Chay mot lan tu thu muc applet:
#   powershell -ExecutionPolicy Bypass -File tools\build-jcardsim.ps1
$ErrorActionPreference = 'Stop'

$appletDir = Split-Path -Parent $PSScriptRoot
$work = Join-Path $env:TEMP 'sc-jcardsim-build'
$out = Join-Path $appletDir 'lib\jcardsim-3.0.5.jar'

# Phien ban co dinh de ca nhom dung cung mot ban.
$jcardsimCommit = 'caa8af2dc195f047fb4fc20efcfc0cbc12fd4be9'
$apiUrl = 'https://raw.githubusercontent.com/martinpaljak/oracle_javacard_sdks/master/jc305u3_kit/lib/api_classic.jar'
$central = 'https://repo1.maven.org/maven2'
$deps = @(
    'org/bouncycastle/bcprov-jdk14/1.84/bcprov-jdk14-1.84.jar',
    'com/esotericsoftware/kryo/5.6.2/kryo-5.6.2.jar',
    'com/esotericsoftware/minlog/1.3.1/minlog-1.3.1.jar',
    'com/esotericsoftware/reflectasm/1.11.9/reflectasm-1.11.9.jar',
    'org/objenesis/objenesis/3.4/objenesis-3.4.jar',
    'org/ow2/asm/asm/7.2/asm-7.2.jar',
    'org/ow2/asm/asm-commons/7.2/asm-commons-7.2.jar',
    'org/ow2/asm/asm-tree/7.2/asm-tree-7.2.jar',
    'org/ow2/asm/asm-util/7.2/asm-util-7.2.jar',
    'org/ow2/asm/asm-analysis/7.2/asm-analysis-7.2.jar'
)

if (Test-Path $work) { Remove-Item -Recurse -Force $work }
New-Item -ItemType Directory -Force (Join-Path $work 'deps'), (Join-Path $work 'classes') | Out-Null

Write-Host 'Tai Java Card API 3.0.5 va thu vien phu thuoc...'
$api = Join-Path $work 'api_classic.jar'
Invoke-WebRequest -UseBasicParsing $apiUrl -OutFile $api
foreach ($d in $deps) {
    Invoke-WebRequest -UseBasicParsing "$central/$d" -OutFile (Join-Path $work ('deps\' + (Split-Path -Leaf $d)))
}

Write-Host "Lay ma nguon jCardSim tai commit $jcardsimCommit..."
$src = Join-Path $work 'jcardsim'
git clone -q https://github.com/licel/jcardsim.git $src
git -C $src checkout -q $jcardsimCommit

# Va bo sinh so ngau nhien: ban goc khong co hat giong nen moi the gia lap trung khoa
# va chu ky ECDSA lo khoa rieng. Xem tools\patch\SecureRandomNullProvider.java.
Copy-Item -Force (Join-Path $PSScriptRoot 'patch\SecureRandomNullProvider.java') `
    (Join-Path $src 'src\main\java\com\licel\jcardsim\crypto\SecureRandomNullProvider.java')

$depJars = (Get-ChildItem (Join-Path $work 'deps') -Filter *.jar | ForEach-Object FullName) -join ';'
$cp = "$api;$depJars"
$classes = Join-Path $work 'classes'

Write-Host 'Bien dich jCardSim...'
$sources = Join-Path $work 'sources.txt'
Get-ChildItem -Recurse (Join-Path $src 'src\main\java') -Filter *.java |
    ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' } |
    Set-Content -Encoding ascii $sources
javac -nowarn --release 11 -encoding UTF-8 -cp $cp -d $classes "@$sources"
if ($LASTEXITCODE -ne 0) { throw 'Bien dich jCardSim that bai' }
$res = Join-Path $src 'src\main\resources'
if (Test-Path $res) { Copy-Item -Recurse -Force "$res\*" $classes }

Write-Host 'Gop lop Java Card API va va lai cho jCardSim...'
Push-Location $classes
jar xf $api
Remove-Item -Recurse -Force META-INF -ErrorAction SilentlyContinue
if (Test-Path 'java') { Remove-Item -Recurse -Force 'java' }
Pop-Location
java -cp "$classes;$depJars" com.licel.jcardsim.utils.JavaCardApiProcessor $classes
if ($LASTEXITCODE -ne 0) { throw 'JavaCardApiProcessor that bai' }

Write-Host 'Gop thu vien phu thuoc...'
Push-Location $classes
foreach ($j in (Get-ChildItem (Join-Path $work 'deps') -Filter *.jar)) {
    if ($j.Name -like 'asm*') { continue }   # chi dung luc va API, khong can khi chay
    jar xf $j.FullName
}
Remove-Item -Force META-INF\*.SF, META-INF\*.DSA, META-INF\*.RSA, META-INF\MANIFEST.MF, module-info.class -ErrorAction SilentlyContinue
Remove-Item -Recurse -Force META-INF\versions -ErrorAction SilentlyContinue
Pop-Location

# Dong goi trong thu muc tam (duong dan ASCII) roi moi chep sang: cong cu jar loi voi
# ky tu tieng Viet trong duong dan khi chay tu Windows PowerShell 5.1.
$tmpJar = Join-Path $work 'jcardsim-3.0.5.jar'
jar cf $tmpJar -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'Dong goi jar that bai' }
New-Item -ItemType Directory -Force (Split-Path -Parent $out) | Out-Null
Copy-Item -Force $tmpJar $out
Write-Host "Xong: $out"
