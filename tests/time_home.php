<?php

$cookie = sys_get_temp_dir().'/b2b_time.txt';
@unlink($cookie);

function hit($url, $post = null) {
    global $cookie;
    $ch = curl_init($url);
    curl_setopt_array($ch, [
        CURLOPT_RETURNTRANSFER => true,
        CURLOPT_COOKIEJAR => $cookie,
        CURLOPT_COOKIEFILE => $cookie,
        CURLOPT_FOLLOWLOCATION => true,
        CURLOPT_TIMEOUT => 20,
    ]);
    if ($post !== null) {
        curl_setopt($ch, CURLOPT_POST, true);
        curl_setopt($ch, CURLOPT_POSTFIELDS, $post);
    }
    $body = curl_exec($ch);
    $code = curl_getinfo($ch, CURLINFO_HTTP_CODE);
    $time = curl_getinfo($ch, CURLINFO_TOTAL_TIME);
    curl_close($ch);
    return [$code, $body, $time];
}

[$c, $body] = hit('http://127.0.0.1:8000/giris');
preg_match('/name="_token" value="([^"]+)"/', $body, $m);
hit('http://127.0.0.1:8000/giris', http_build_query([
    '_token' => $m[1] ?? '',
    'cari_kodu' => '120.01.001',
    'sifre' => '123456',
]));

[$code, $home, $t] = hit('http://127.0.0.1:8000/');
echo 'HOME code='.$code.' time_ms='.round($t * 1000).' len='.strlen($home).' has='.(str_contains($home, 'Kampany') ? 'yes' : 'no').PHP_EOL;
