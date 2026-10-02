# Bilgisayara çekme ve dal düzeni

Güncel bütünleşmiş kodun dalı `main`dir. Eski `gpt-5.6/*`, `temp-live` ve `railway-laravel-live` dalları güncel uygulamanın başlangıcı değildir. Repository adı tarihsel olarak Laravel içerir; güncel uygulama React/Next.js ve Java/Spring Boot’tur.

## Yeni kopya

GitHub hesabınızın bu özel repoya erişimi olan terminalde:

```bash
git clone --branch main https://github.com/cebrailbagatarhan/29harf-b2b-laravel.git
cd 29harf-b2b-laravel
```

Kurulum için kök README’deki yerel geliştirme adımlarını izleyin. GitHub Desktop’ta aynı repoyu klonlayıp Current Branch olarak `main` seçin.

## Mevcut kopyayı güncelleme

Önce mevcut durumu okuyun:

```bash
git status
git branch -vv
git fetch origin
```

`origin` bu repoya ait olmalı. Çalışma ağacı temiz ve `main` üzerinde yerel, paylaşılmamış commit yoksa:

```bash
git switch main
git pull --ff-only origin main
```

Yerel `main` henüz yoksa `git switch --track origin/main` kullanın. İlerleme yalnız ileri yönlüdür; `--ff-only`, geçmişler ayrışmışsa otomatik birleştirmek yerine durur.

Kaydedilmemiş değişiklik varsa önce kendi çalışma dalınızda dosyaları inceleyip commit edin; parola/ortam dosyalarını eklemeyin. Yerel `main` commit’leri varsa önce benzersiz isimli bir yedek dalı oluşturun (`git branch backup/local-main-YYYYMMDD`). Ardından `git log --oneline --left-right main...origin/main` ile farkı inceleyin; gereken commit’leri ayrı geliştirme dalında uzlaştırın. Hata mesajını ve `git status`/`git branch -vv` sonucunu paylaşmak, bilgisayardaki özel durumu kayıpsız çözmek için yeterlidir. Kimlik bilgisi içeren uzak adresleri paylaşmayın.

`reset --hard`, `clean -fd`, `pull --allow-unrelated-histories` veya force-push genel bir çekme hatası çözümü olarak kullanılmaz. Eski dalın silinmesi de yerel merge çakışmasını çözmez.

2 Ekim incelemesinde #23 (ticaret düzeltmeleri) ve #24 (eski yol haritası) güncel `main` ile çakışıyordu. #23 üç yönlü merge ile güncel koda uyarlandı; kategori hedefli kuponlar ve yeni katalog korunarak 97 Java ve 75 browser testiyle doğrulandı. #24 dalı korunuyor; güncel kodun üzerine eski dosyaları kopyalayarak birleştirmeyin. #24’teki eski Laravel’i koruma yönlendirmesi güncel AGENTS.md kararıyla geçersizdir. Bu açık PR’lar, bilgisayardaki bir `git pull` hatasının tek başına kanıtı değildir; yerel hatanın tam çıktısı ayrıca incelenmelidir.

## Geliştirme ve canlı yayın

Yeni işler güncel `main`den açılır; PR doğrudan `main`i hedefler. Testleri geçen teslimler merge commit’iyle alınır; paylaşılan geçmiş yeniden yazılmaz. Aktif PR dalında yapılan işi almak isteyen geliştirici o dalı ayrıca seçer.

`main`e merge, canlı yayın izni değildir. Kullanıcının açık yayın talimatı gelene kadar deployment ve üretim migration çalıştırılmaz. 2 Ekim 2026 kontrolünde Railway’in üç uygulama servisindeki watchPatterns `/__manual_release_only__/**` idi. Bu tarihsel kontrol, gelecekte ayarların değişmeyeceği garantisi değildir; her yayın öncesi tekrar doğrulanır.
