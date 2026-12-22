$ErrorActionPreference = 'Stop'
# Bật PostgreSQL riêng cho bản demo (cổng 55432) rồi chạy backend. Dùng khi máy không có Docker.
# Dữ liệu giữ ở %LOCALAPPDATA% vì initdb không nhận đường dẫn có dấu tiếng Việt.
$bin = 'C:\Program Files\PostgreSQL\17\bin'
$home_ = Join-Path $env:LOCALAPPDATA 'SC-theChungCu'
$data = Join-Path $home_ 'pgdata'
$password = 'sc_dev_password'   # mật khẩu dev trong .env.example
$env:PGPASSWORD = $password

if (-not (Test-Path -LiteralPath "$data\PG_VERSION")) {
    New-Item -ItemType Directory -Force -Path $home_ | Out-Null
    $pwfile = Join-Path $home_ 'pw.tmp'
    Set-Content -LiteralPath $pwfile -Value $password -Encoding ascii
    & "$bin\initdb.exe" -D $data -U sc_app -A scram-sha-256 "--pwfile=$pwfile" -E UTF8 --no-locale | Out-Null
    $failed = $LASTEXITCODE -ne 0
    Remove-Item -LiteralPath $pwfile
    if ($failed) { throw 'Không khởi tạo được CSDL.' }
}

& "$bin\pg_isready.exe" -q -h localhost -p 55432
if ($LASTEXITCODE -ne 0) {
    Start-Process -FilePath "$bin\pg_ctl.exe" -WindowStyle Hidden `
        -ArgumentList 'start', '-D', "`"$data`"", '-o', '"-p 55432"', '-l', "`"$home_\postgres.log`""
    foreach ($i in 1..30) {
        Start-Sleep -Seconds 1
        & "$bin\pg_isready.exe" -q -h localhost -p 55432
        if ($LASTEXITCODE -eq 0) { break }
    }
    if ($LASTEXITCODE -ne 0) { throw "PostgreSQL không khởi động được, xem $home_\postgres.log" }
}

$exists = & "$bin\psql.exe" -h localhost -p 55432 -U sc_app -d postgres -tAc "select 1 from pg_database where datname='sc_chungcu'"
if ($exists -ne '1') { & "$bin\createdb.exe" -h localhost -p 55432 -U sc_app sc_chungcu }

Set-Location -LiteralPath $PSScriptRoot
$jar = 'target\access-backend-0.1.0-SNAPSHOT.jar'
& .\mvnw.cmd -q -DskipTests package   # luôn đóng gói lại để không chạy nhầm bản cũ
if ($LASTEXITCODE -ne 0) { throw 'Đóng gói backend thất bại (backend cũ còn đang chạy thì tắt nó trước).' }
# Giữ nguyên khóa quản trị giữa các lần chạy, để thẻ đã cấp vẫn nhận lệnh mở khóa PIN.
$keyFile = Join-Path $home_ 'management-key.pem'
if (-not (Test-Path -LiteralPath $keyFile)) {
    $generator = Join-Path $home_ 'GenKey.java'
    Set-Content -LiteralPath $generator -Encoding ascii -Value @'
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

public class GenKey {
    public static void main(String[] args) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        byte[] key = generator.generateKeyPair().getPrivate().getEncoded();
        System.out.println("-----BEGIN PRIVATE KEY-----" + Base64.getEncoder().encodeToString(key)
                + "-----END PRIVATE KEY-----");
    }
}
'@
    $pem = & java $generator
    if ($LASTEXITCODE -ne 0) { throw 'Không tạo được khóa quản trị.' }
    Set-Content -LiteralPath $keyFile -Encoding ascii -Value $pem
}
$env:APP_MANAGEMENT_PRIVATE_KEY_PEM = (Get-Content -LiteralPath $keyFile -Raw).Trim()
$env:DB_URL = 'jdbc:postgresql://localhost:55432/sc_chungcu'
$env:DB_USER = 'sc_app'
$env:DB_PASSWORD = $password
java -jar $jar
