$ErrorActionPreference = 'Stop'
# Tải OpenJFX từ Maven Central vào desktop\lib và đối chiếu SHA-1 do Maven công bố.
$version = '21.0.5'
$lib = Join-Path $PSScriptRoot 'lib'
New-Item -ItemType Directory -Force -Path $lib | Out-Null

foreach ($module in 'base', 'graphics', 'controls') {
    $name = "javafx-$module-$version-win.jar"
    $url = "https://repo1.maven.org/maven2/org/openjfx/javafx-$module/$version/$name"
    $target = Join-Path $lib $name
    if (-not (Test-Path -LiteralPath $target)) {
        Invoke-WebRequest -Uri $url -OutFile $target -UseBasicParsing
    }
    $response = Invoke-WebRequest -Uri "$url.sha1" -UseBasicParsing
    $text = if ($response.Content -is [byte[]]) { [Text.Encoding]::ASCII.GetString($response.Content) } else { $response.Content }
    $expected = $text.Trim().Split(' ')[0]
    $actual = (Get-FileHash -LiteralPath $target -Algorithm SHA1).Hash
    if ($actual -ne $expected) {
        Remove-Item -LiteralPath $target
        throw "Sai mã kiểm tra: $name"
    }
    "OK $name"
}
