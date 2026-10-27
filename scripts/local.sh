#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
action="${1:-baslat}"
case "$action" in baslat|guncelle|durdur|durum|gunluk) ;; *) echo 'Kullanim: bash baslat.sh [baslat|guncelle|durdur|durum|gunluk]' >&2; exit 1 ;; esac
fail() { echo "$1" >&2; exit 1; }
command -v docker >/dev/null 2>&1 || fail 'Docker bulunamadi. Docker Desktop kurup acin; Linux icin Docker Engine + Compose kullanilabilir.'
docker compose version >/dev/null 2>&1 || fail 'Docker Compose bulunamadi. Docker Desktop / Compose eklentisini guncelleyin.'

# Bir uzak Docker context'ine yanlislikla yayin yapmayin.
if [[ -n "${DOCKER_HOST:-}" && -z "${DOCKER_CONTEXT:-}" ]]; then
  endpoint="$DOCKER_HOST"
else
  endpoint="$(docker context inspect --format '{{.Endpoints.docker.Host}}')"
fi
case "$endpoint" in unix://*|npipe://*|tcp://localhost:*|tcp://127.0.0.1:*) ;; *) fail 'Yerel Docker context secin. Bu baslatici uzak Docker sunucusuna baglanmaz.' ;; esac
docker info >/dev/null 2>&1 || fail 'Docker calismiyor. Docker Desktop uygulamasini acip tekrar deneyin.'
[[ "$(docker info --format '{{.OSType}}')" == linux ]] || fail 'Docker Desktop icinde Linux containers secin.'

umask 077
if [[ ! -f .local/.env ]]; then
  [[ "$action" == baslat || "$action" == guncelle ]] || fail 'Henuz yerel kurulum yok. Once baslat komutunu calistirin.'
  if docker volume inspect 29harf-local_postgres >/dev/null 2>&1; then
    fail 'Yerel veritabani var, fakat .local/.env kayip. Eski .local klasorunu geri koyun. Veriler ve parolalar degistirilmedi.'
  fi
  mkdir -p .local
  # 32 rastgele bayt; shell veya Compose ozel karakterleri icermeyen hex.
  db_password="$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')"
  admin_password="$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
  [[ ${#db_password} == 64 && ${#admin_password} == 48 ]] || fail 'Rastgele parola uretilemedi.'
  printf 'HARF_LOCAL_DB_PASSWORD=%s\nHARF_LOCAL_ADMIN_PASSWORD=%s\n' "$db_password" "$admin_password" > .local/.env
  printf 'Yalniz bu bilgisayardaki yerel panel icindir. Bu dosyayi paylasmayin.\nAdres: http://localhost:3001\nE-posta: yonetici@example.test\nParola: %s\n' "$admin_password" > .local/YONETICI.txt
fi
# Demo odeme saglayicisi anahtari: eski kurulumlara da bir kez eklenir.
if ! grep -q '^HARF_LOCAL_PAYMENT_SECRET=' .local/.env; then
  payment_secret="$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')"
  [[ ${#payment_secret} == 64 ]] || fail 'Rastgele demo odeme anahtari uretilemedi.'
  printf 'HARF_LOCAL_PAYMENT_SECRET=%s\n' "$payment_secret" >> .local/.env
fi
# Ortam degiskenlerinin yerel kayitli parolalari ezmesini onle.
unset HARF_LOCAL_DB_PASSWORD HARF_LOCAL_ADMIN_PASSWORD HARF_LOCAL_PAYMENT_SECRET
compose=(docker compose --project-name 29harf-local --parallel 1 --env-file .local/.env -f compose.local.yml)
case "$action" in
  durdur) "${compose[@]}" down; echo 'Durduruldu. Veritabani ve fotograflar korundu.'; exit ;;
  durum) "${compose[@]}" ps; exit ;;
  gunluk) "${compose[@]}" logs --tail 100; exit ;;
esac

build=false
[[ "$action" == guncelle ]] && build=true
for service in commerce-api storefront admin; do
  docker image inspect "29harf-local-$service" >/dev/null 2>&1 || build=true
done
if $build; then
  echo 'Yerel uygulama hazirlaniyor. Ilk kurulum internet gerektirir ve birkac dakika surebilir.'
  "${compose[@]}" build
fi
if ! "${compose[@]}" up -d --no-build --wait --wait-timeout 240; then
  "${compose[@]}" ps >&2
  fail 'Baslatilamadi. 3000, 3001 ve 8081 portlarini kontrol edin. Ayrinti: bash baslat.sh gunluk'
fi
echo 'Magaza: http://localhost:3000'
echo 'Yonetim: http://localhost:3001'
echo 'Yonetici giris bilgileri: .local/YONETICI.txt'
echo 'Durdurmak icin: bash baslat.sh durdur'
