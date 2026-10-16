# Canlı gösterim kontrol listesi — bilgisayar

Hazırlık: 15 Ekim 2026. Gösterim kullanıcının açık talimatıyla yapılır; bu belge talimat beklenirken hazırlanmıştır. `main`e birleştirme canlı yayın değildir. Railway yayını 16 Ekim 2026 kullanıcı talimatıyla repodan kaldırıldı.

Yerel ortam demo/önizleme modudur: gerçek ödeme, Netsis, kargo, e-fatura ve e-posta sağlayıcısı bağlı değildir. Ödeme demo sağlayıcıyla, e-postalar geliştirme posta kutusuyla gösterilir.

## A. Bilgisayarda (Docker Desktop)

1. Docker Desktop açık olsun.
2. Güncel kodu çek: `git checkout main && git pull` (ZIP ile çalışıyorsan yeni ZIP'i indir).
3. Windows: `baslat.cmd guncelle` — macOS/Linux: `bash baslat.sh guncelle`. İlk kurulumsa `baslat.cmd` / `bash baslat.sh` yeterli.
4. Hazır olunca:
   - Mağaza: http://localhost:3000
   - Yönetim paneli: http://localhost:3001
   - Yönetici giriş bilgisi: `.local/YONETICI.txt`
5. Durdurma: `baslat.cmd durdur` / `bash baslat.sh durdur`. Veriler korunur.

Sorun olursa: [YEREL_KULLANIM.md](../development/YEREL_KULLANIM.md). CI'daki `local-stack` işi bu kurulumu her turda baştan doğrular.

## B. Gösterim akışı önerisi

1. Mağaza ana sayfa → kategori → filtre → ürün (varyant, "12'li kutu" birimi, yorumlar, birlikte alınanlar).
2. Sepet → otomatik kampanya ve kupon → ödeme (demo sağlayıcı) → sipariş.
3. Hesabım: siparişler, kargo zaman çizelgesi, değerlendirmeler, fiyat/stok alarmları, oturumlar.
4. Panel: sipariş → depo toplama → barkod etiketi → kargo; iade ve onay; otomatik kampanyalar; raporlar; `/performans`; personel iki adımlı doğrulama (`/guvenlik`).
