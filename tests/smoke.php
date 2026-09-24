<?php

/**
 * HTTP smoke + flow tests for 29 Harf Avm B2B
 * Run: php tests/smoke.php
 */

$base = getenv('APP_URL') ?: 'http://127.0.0.1:8000';
$cookieFile = sys_get_temp_dir().DIRECTORY_SEPARATOR.'b2b_smoke_cookies.txt';
@unlink($cookieFile);

function req(string $method, string $url, array $opts = []): array
{
    global $cookieFile;
    $ch = curl_init($url);
    curl_setopt_array($ch, [
        CURLOPT_RETURNTRANSFER => true,
        CURLOPT_FOLLOWLOCATION => false,
        CURLOPT_CUSTOMREQUEST => $method,
        CURLOPT_HEADER => true,
        CURLOPT_COOKIEJAR => $cookieFile,
        CURLOPT_COOKIEFILE => $cookieFile,
        CURLOPT_TIMEOUT => 20,
        CURLOPT_HTTPHEADER => $opts['headers'] ?? [],
    ]);
    if (! empty($opts['body'])) curl_setopt($ch, CURLOPT_POSTFIELDS, $opts['body']);
    $raw = curl_exec($ch);
    $err = curl_error($ch);
    $code = (int) curl_getinfo($ch, CURLINFO_HTTP_CODE);
    $headerSize = (int) curl_getinfo($ch, CURLINFO_HEADER_SIZE);
    curl_close($ch);

    return [
        'code' => $code,
        'headers' => substr((string) $raw, 0, $headerSize),
        'body' => substr((string) $raw, $headerSize),
        'error' => $err,
        'location' => null,
    ];
}

function locationOf(array $res): ?string
{
    if (preg_match('/^Location:\s*(.+)$/mi', $res['headers'], $m)) return trim($m[1]);
    return null;
}

function assertTrue(bool $cond, string $msg, array &$results): void
{
    $results[] = ['ok' => $cond, 'msg' => $msg];
    echo ($cond ? '[OK] ' : '[FAIL] ').$msg.PHP_EOL;
}

$results = [];
$r = req('GET', $base.'/');
assertTrue($r['code'] === 302 && str_contains((string) locationOf($r), '/giris'), 'Guest / redirects to /giris', $results);

$r = req('GET', $base.'/giris');
assertTrue($r['code'] === 200 && str_contains($r['body'], 'Cari Kodu'), 'GET /giris renders login', $results);
preg_match('/name="_token" value="([^"]+)"/', $r['body'], $tokenMatch);
$token = $tokenMatch[1] ?? '';
assertTrue($token !== '', 'CSRF token present', $results);

$r = req('POST', $base.'/giris', [
    'headers' => ['Content-Type: application/x-www-form-urlencoded'],
    'body' => http_build_query(['_token' => $token, 'cari_kodu' => '120.01.001', 'sifre' => '123456']),
]);
$loc = (string) locationOf($r);
assertTrue($r['code'] === 302 && ($loc === '/' || str_ends_with(rtrim($loc, '/'), '127.0.0.1:8000') || str_ends_with($loc, '/')), 'Login redirects home (got '.$r['code'].' '.$loc.')', $results);

$pages = [
    '/' => 'Kampanyalı',
    '/ara?q=kalem' => 'Ürün',
    '/yeni' => 'Yeni',
    '/yenialim' => 'Yeni',
    '/kampanyalar' => 'Kampanya',
    '/kategori/hirdavat' => 'Hırdavat',
    '/sepetim' => 'Sepet',
    '/siparisgecmisi' => 'Sipariş',
    '/cariekstre' => 'Cari',
    '/odemelerim' => 'Ödeme',
    '/kataloglar' => 'Katalog',
    '/sayfa/1' => 'Hakkımızda',
];

foreach ($pages as $path => $needle) {
    $r = req('GET', $base.$path);
    assertTrue($r['code'] === 200 && str_contains($r['body'], $needle), "GET {$path} => 200 + '{$needle}'", $results);
}

$r = req('GET', $base.'/kategori/bu-kategori-yok');
assertTrue(in_array($r['code'], [404, 500], true) || str_contains($r['body'], 'bulunamadı') || $r['code'] === 404, 'Invalid category fails safely', $results);

$r = req('GET', $base.'/ara');
preg_match('/\/stok\/([0-9A-Za-z\.-]+)/', $r['body'], $stok);
$stokKodu = $stok[1] ?? null;
assertTrue($stokKodu !== null, 'Found stok link on /ara', $results);
if ($stokKodu) {
    $r = req('GET', $base.'/stok/'.$stokKodu);
    assertTrue($r['code'] === 200 && str_contains($r['body'], 'Sepete At'), "GET /stok/{$stokKodu}", $results);
}

$r = req('GET', $base.'/_netrakod');
assertTrue(in_array($r['code'], [403, 302], true), 'Customer blocked from admin', $results);

$r = req('GET', $base.'/');
assertTrue(str_contains($r['body'], '<title>Anasayfa - 29 Harf Avm B2B</title>') || str_contains($r['body'], 'Anasayfa'), 'Home title present', $results);
assertTrue(! str_contains($r['body'], 'alpinejs@2'), 'Alpine 2 not loaded', $results);

$failed = count(array_filter($results, fn ($x) => ! $x['ok']));
$passed = count($results) - $failed;
echo PHP_EOL."Passed: {$passed} / ".count($results)." | Failed: {$failed}".PHP_EOL;
exit($failed > 0 ? 1 : 0);
