param([ValidateSet('baslat', 'guncelle', 'durdur', 'durum', 'gunluk')][string]$Action = 'baslat')
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)

function Invoke-Docker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw 'Docker islemi tamamlanamadi. Ayrinti icin: baslat.cmd gunluk' }
}
function Test-DockerCommand {
    # Windows PowerShell 5.1 treats native stderr as an ErrorRecord.
    # Expected misses (first-install images/volume) must not abort setup.
    $previousPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        & docker @args *> $null
        return $LASTEXITCODE -eq 0
    } finally { $ErrorActionPreference = $previousPreference }
}
function New-LocalPassword([int]$Length) {
    $bytes = New-Object byte[] $Length
    $random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $random.GetBytes($bytes) } finally { $random.Dispose() }
    return ([BitConverter]::ToString($bytes)).Replace('-', '').ToLowerInvariant()
}

try {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        throw 'Docker bulunamadi. Docker Desktop kurup acin.'
    }
    if (-not (Test-DockerCommand compose version)) { throw 'Docker Compose bulunamadi. Docker Desktop / Compose eklentisini guncelleyin.' }
    if ($env:DOCKER_HOST -and -not $env:DOCKER_CONTEXT) {
        $endpoint = $env:DOCKER_HOST
    } else {
        $endpoint = Invoke-Docker context inspect --format '{{.Endpoints.docker.Host}}'
    }
    if ($endpoint -notmatch '^(unix://|npipe://|tcp://(localhost|127\.0\.0\.1):)') {
        throw 'Yerel Docker context secin. Bu baslatici uzak Docker sunucusuna baglanmaz.'
    }
    if (-not (Test-DockerCommand info)) { throw 'Docker calismiyor. Docker Desktop uygulamasini acip tekrar deneyin.' }
    if ((Invoke-Docker info --format '{{.OSType}}') -ne 'linux') { throw 'Docker Desktop icinde Linux containers secin.' }

    if (-not (Test-Path '.local/.env')) {
        if ($Action -notin @('baslat', 'guncelle')) { throw 'Henuz yerel kurulum yok. Once baslat komutunu calistirin.' }
        if (Test-DockerCommand volume inspect 29harf-local_postgres) {
            throw 'Yerel veritabani var, fakat .local/.env kayip. Eski .local klasorunu geri koyun. Veriler ve parolalar degistirilmedi.'
        }
        New-Item -ItemType Directory -Force '.local' | Out-Null
        $dbPassword = New-LocalPassword 32
        $adminPassword = New-LocalPassword 24
        $encoding = New-Object System.Text.UTF8Encoding($false)
        [IO.File]::WriteAllText((Join-Path $PWD '.local/.env'), "HARF_LOCAL_DB_PASSWORD=$dbPassword`nHARF_LOCAL_ADMIN_PASSWORD=$adminPassword`n", $encoding)
        [IO.File]::WriteAllText((Join-Path $PWD '.local/YONETICI.txt'), "Yalniz bu bilgisayardaki yerel panel icindir. Bu dosyayi paylasmayin.`nAdres: http://localhost:3001`nE-posta: yonetici@example.test`nParola: $adminPassword`n", $encoding)
    }
    # Demo odeme saglayicisi anahtari: eski kurulumlara da bir kez eklenir.
    if (-not (Select-String -Path '.local/.env' -Pattern '^HARF_LOCAL_PAYMENT_SECRET=' -Quiet)) {
        $paymentSecret = New-LocalPassword 32
        [IO.File]::AppendAllText((Join-Path $PWD '.local/.env'), "HARF_LOCAL_PAYMENT_SECRET=$paymentSecret`n", (New-Object System.Text.UTF8Encoding($false)))
    }
    Remove-Item Env:HARF_LOCAL_DB_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:HARF_LOCAL_ADMIN_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:HARF_LOCAL_PAYMENT_SECRET -ErrorAction SilentlyContinue
    $composeArgs = @('compose', '--project-name', '29harf-local', '--parallel', '1', '--env-file', '.local/.env', '-f', 'compose.local.yml')
    switch ($Action) {
        'durdur' { Invoke-Docker @composeArgs down; Write-Host 'Durduruldu. Veritabani ve fotograflar korundu.'; exit 0 }
        'durum' { Invoke-Docker @composeArgs ps; exit 0 }
        'gunluk' { Invoke-Docker @composeArgs logs --tail 100; exit 0 }
    }
    $build = $Action -eq 'guncelle'
    foreach ($service in @('commerce-api', 'storefront', 'admin')) {
        if (-not (Test-DockerCommand image inspect "29harf-local-$service")) { $build = $true }
    }
    if ($build) {
        Write-Host 'Yerel uygulama hazirlaniyor. Ilk kurulum internet gerektirir ve birkac dakika surebilir.'
        Invoke-Docker @composeArgs build
    }
    Invoke-Docker @composeArgs up -d --no-build --wait --wait-timeout 240
    Write-Host 'Magaza: http://localhost:3000'
    Write-Host 'Yonetim: http://localhost:3001'
    Write-Host 'Yonetici giris bilgileri: .local/YONETICI.txt'
    Write-Host 'Durdurmak icin: baslat.cmd durdur'
    exit 0
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    Write-Host 'Baslatma hatasinda 3000, 3001 ve 8081 portlarini da kontrol edin.'
    exit 1
}
