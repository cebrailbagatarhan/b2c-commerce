<?php

namespace Database\Seeders;

use App\Models\BankAccount;
use App\Models\Banner;
use App\Models\CariHareket;
use App\Models\Catalog;
use App\Models\Category;
use App\Models\CreditCardRate;
use App\Models\Page;
use App\Models\Payment;
use App\Models\Product;
use App\Models\User;
use App\Models\UserCari;
use Illuminate\Database\Seeder;
use Illuminate\Support\Str;

class DatabaseSeeder extends Seeder
{
    public function run(): void
    {
        $admin = User::create([
            'name' => 'Admin',
            'email' => 'admin@29harfavm.com',
            'password' => 'admin123',
            'cari_kodu' => 'ADMIN',
            'unvan' => 'Netrakod Yönetici',
            'telefon' => '02422436003',
            'is_admin' => true,
            'bakiye' => 0,
        ]);

        $musteri = User::create([
            'name' => 'Demo Müşteri',
            'email' => 'demo@29harfavm.com',
            'password' => '123456',
            'cari_kodu' => '120.01.001',
            'unvan' => 'Demo Ticaret Ltd. Şti.',
            'telefon' => '05321234567',
            'is_admin' => false,
            'bakiye' => 2450.75,
        ]);

        UserCari::create([
            'user_id' => $musteri->id,
            'cari_kodu' => '120.01.001',
            'unvan' => 'Demo Ticaret Ltd. Şti.',
        ]);
        UserCari::create([
            'user_id' => $musteri->id,
            'cari_kodu' => '120.01.002',
            'unvan' => 'Demo Şube 2',
        ]);

        $tree = [
            'Hırdavat' => ['Bahçe Malzemeleri', 'Banyo Gereçleri', 'Boya Malzemeleri', 'Duvar ve Raf Aksesuarları', 'El Aletleri', 'Elektrik Malzemeleri', 'Hırdavat', 'Musluk Grubu', 'Nalbur', 'Su Malzemeleri', 'Süpürge Aksesuarları', 'Yapıştırıcılar'],
            'Kırtasiye' => ['Kalemler', 'Keçeli Kalemler', 'Kırtasiye Malzemeleri', 'Ofis Malzemeleri', 'Okul Çantaları', 'Okul Malzemeleri', 'Sanatsal Malzemeler', 'Silgiler', 'Uçlar Kalemtıraşlar'],
            'Kozmetik' => ['Ağız Bakımı', 'Banyo Gereçleri', 'El ve Vücut Bakımı', 'Erkek Bakımı', 'Hijyen Ürünleri', 'Kişisel Bakım', 'Makyaj ve Güzellik', 'Parfümeri'],
            'Elektrik' => ['Aydınlatma', 'Elektrik Malzemeleri', 'LED Aydınlatma', 'Priz Grupları'],
            'Elektronik' => ['Aksesuar Grubu', 'Elektronik Ürünler', 'Müzik Aletleri', 'Telefon Aksesuarları'],
            'Mobilya' => ['Bahçe Mobilyaları', 'Masa ve Sandalyeler', 'Mobilya Aksesuarları', 'Raf Sistemleri'],
            'Oyuncak' => ['Bebek Oyuncak Grubu', 'Bisiklet ve Motorlar', 'Eğitici Oyunlar', 'Peluş Oyuncaklar', 'Parti Malzemeleri', 'Spor Oyun Aletleri'],
            'Lux Hırdavat' => ['Ayna Grubu', 'Bıçak Grubu', 'Çakmaklar Gazlar', 'Fener Grubu', 'Pil Grubu', 'Mumlar'],
            'Saraciye' => ['Çantalar', 'Cüzdan ve Kartlıklar', 'Kemerler', 'Valizler'],
            'Tekstil' => ['Ev Tekstili', 'Giyim', 'Giyim Aksesuarları', 'İç Giyim', 'Terlik Grubu'],
            'Temizlik' => ['Banyo Gereçleri', 'Bulaşık Kimyasalları', 'Çamaşır Kimyasalları', 'Genel Temizlik', 'Kağıt Grubu', 'Sabun Grubu'],
            'Züccaciye' => ['Ahşap Ürünler', 'Cam Ürünler', 'Mutfak Eşyaları', 'Plastik Ürünler', 'Saklama Kapları', 'Tencere Tava Caydanlık Grubu'],
        ];

        $sort = 1;
        $flatCats = [];
        foreach ($tree as $ana => $alts) {
            $parent = Category::create([
                'slug' => Str::slug($ana),
                'name' => $ana,
                'parent_id' => null,
                'sort_order' => $sort++,
            ]);
            $flatCats[] = [$parent, null];
            $i = 1;
            foreach ($alts as $alt) {
                $child = Category::create([
                    'slug' => Str::slug($ana.'-'.$alt),
                    'name' => $alt,
                    'parent_id' => $parent->id,
                    'sort_order' => $i++,
                ]);
                $flatCats[] = [$parent, $child];
            }
        }

        $urunAdlari = [
            'Silikon Conta 1/2', 'LED Ampul 9W', 'Mutfak Süngeri 3\'lü', 'Tükenmez Kalem Mavi',
            'Plastik Saklama Kabı 1L', 'Peluş Ayı 30cm', 'Bulaşık Deterjanı 750ml', 'USB Kablo Tip-C',
            'Bahçe Hortumu 15m', 'Makas Ofis Tipi', 'Çaydanlık 3L', 'Terlik Erkek 42',
            'Priz Topraklı Üçlü', 'Defter A5 Kareli', 'Cam Kavanoz 750ml', 'Oyuncak Araba Kumandalı',
            'Yapıştırıcı Super Glue', 'Parfüm Erkek 100ml', 'Masa Sandalyesi Plastik', 'Fener LED Şarjlı',
        ];

        $markalar = ['Generic', 'LuxHome', 'OfficePro', 'KidsFun', 'CleanMax', 'TechLite'];
        $kod = 1700001;

        for ($i = 0; $i < 80; $i++) {
            [$ana, $alt] = $flatCats[array_rand($flatCats)];
            $fiyat = round(mt_rand(1500, 85000) / 100, 2);
            $liste = round($fiyat * 1.35, 2);
            $kampanya = $i % 7 === 0;
            $yeni = $i % 5 === 0;
            $yeniAlim = $i % 9 === 0;

            Product::create([
                'stok_kodu' => str_pad((string) ($kod + $i), 8, '0', STR_PAD_LEFT),
                'stok_adi' => $urunAdlari[$i % count($urunAdlari)].' '.($i + 1),
                'aciklama' => 'Toptan satışa uygun kaliteli ürün. Antalya deposundan sevkiyat.',
                'kategori1' => $ana->name,
                'kategori2' => $alt?->name,
                'kategori3' => null,
                'marka' => $markalar[$i % count($markalar)],
                'br1' => 'AD',
                'min_satis' => '1',
                'fiyat1' => $kampanya ? round($fiyat * 0.85, 2) : $fiyat,
                'fiyat2' => $fiyat,
                'fiyat4' => $liste,
                'alis_fiyat2' => round($fiyat * 0.7, 2),
                'kdv_orani' => 20,
                'barkod1' => '869'.str_pad((string) ($kod + $i), 10, '0', STR_PAD_LEFT),
                'artirim_miktari' => 1,
                'indirim' => $kampanya ? 15 : 0,
                'indirim_turu' => $kampanya ? 'oran' : null,
                'durum' => 1,
                'yeni' => $yeni,
                'yeni_alim' => $yeniAlim,
                'kampanya' => $kampanya ? 1 : 0,
                'stok_miktari' => mt_rand(20, 500),
            ]);
        }

        Banner::insert([
            ['baslik' => 'Yaz Kampanyası', 'gorsel' => 'https://placehold.co/1400x400/0c4a6e/ffffff?text=Yaz+Kampanyasi', 'link' => '/kampanyalar', 'sira' => 1, 'aktif' => 1, 'created_at' => now(), 'updated_at' => now()],
            ['baslik' => 'Yeni Sezon Ürünleri', 'gorsel' => 'https://placehold.co/1400x400/c2410c/ffffff?text=Yeni+Sezon', 'link' => '/yeni', 'sira' => 2, 'aktif' => 1, 'created_at' => now(), 'updated_at' => now()],
            ['baslik' => 'Züccaciye Fırsatları', 'gorsel' => 'https://placehold.co/1400x400/134e4a/ffffff?text=Zuccaciye', 'link' => '/kategori/zuccaciye', 'sira' => 3, 'aktif' => 1, 'created_at' => now(), 'updated_at' => now()],
        ]);

        Catalog::insert([
            ['baslik' => 'Genel Katalog 2026', 'dosya' => '#', 'kapak' => null, 'aktif' => 1, 'created_at' => now(), 'updated_at' => now()],
            ['baslik' => 'Oyuncak Kataloğu', 'dosya' => '#', 'kapak' => null, 'aktif' => 1, 'created_at' => now(), 'updated_at' => now()],
            ['baslik' => 'Züccaciye Kataloğu', 'dosya' => '#', 'kapak' => null, 'aktif' => 1, 'created_at' => now(), 'updated_at' => now()],
        ]);

        Page::insert([
            ['id' => 1, 'baslik' => 'Hakkımızda', 'slug' => 'hakkimizda', 'icerik' => "29 Harf Avm, Antalya merkezli toptan ve perakende tedarik zinciri sunan bir B2B platformudur.\n\nZüccaciye, hırdavat, kırtasiye, oyuncak ve kozmetik sektörlerinde geniş ürün yelpazesi ile hizmet vermekteyiz.", 'created_at' => now(), 'updated_at' => now()],
            ['id' => 2, 'baslik' => 'İletişim', 'slug' => 'iletisim', 'icerik' => "Adres: Muratpaşa Mah. Emrah Cad. Mengi Apt. No:23/2, Antalya\nTelefon: 0 242 243 60 03\nE-posta: coskunspot@hotmail.com\nWhatsApp: +90 545 630 07 07", 'created_at' => now(), 'updated_at' => now()],
            ['id' => 3, 'baslik' => 'Gizlilik Sözleşmesi', 'slug' => 'gizlilik', 'icerik' => "Bu site üzerinden toplanan kişisel veriler, yalnızca sipariş ve cari hesap süreçleri için kullanılmaktadır.\n\nVerileriniz üçüncü taraflarla paylaşılmaz.", 'created_at' => now(), 'updated_at' => now()],
        ]);

        BankAccount::insert([
            ['banka_adi' => 'Ziraat Bankası', 'hesap_adi' => '29 Harf Avm', 'iban' => 'TR00 0001 0000 0000 0000 0000 01', 'sube' => 'Antalya', 'aktif' => 1, 'created_at' => now(), 'updated_at' => now()],
            ['banka_adi' => 'İş Bankası', 'hesap_adi' => '29 Harf Avm', 'iban' => 'TR00 0006 4000 0000 0000 0000 02', 'sube' => 'Muratpaşa', 'aktif' => 1, 'created_at' => now(), 'updated_at' => now()],
            ['banka_adi' => 'Garanti BBVA', 'hesap_adi' => '29 Harf Avm', 'iban' => 'TR00 0006 2000 0000 0000 0000 03', 'sube' => 'Antalya', 'aktif' => 1, 'created_at' => now(), 'updated_at' => now()],
        ]);

        foreach (['Ziraat Bankası', 'İş Bankası', 'Garanti BBVA', 'Yapı Kredi', 'Akbank'] as $banka) {
            CreditCardRate::create([
                'banka' => $banka,
                'taksit_2' => 1.50,
                'taksit_3' => 2.20,
                'taksit_4' => 2.90,
                'taksit_5' => 3.50,
                'taksit_6' => 4.10,
                'taksit_7' => 4.70,
                'taksit_8' => 5.30,
                'taksit_9' => 5.90,
            ]);
        }

        CariHareket::create([
            'user_id' => $musteri->id,
            'tarih' => now()->subDays(20),
            'belge_no' => 'ACH-1001',
            'aciklama' => 'Açılış bakiyesi',
            'tur' => 'borc',
            'borc' => 5000,
            'alacak' => 0,
            'bakiye' => 5000,
        ]);
        CariHareket::create([
            'user_id' => $musteri->id,
            'tarih' => now()->subDays(10),
            'belge_no' => 'TAH-2001',
            'aciklama' => 'Havale tahsilat',
            'tur' => 'alacak',
            'borc' => 0,
            'alacak' => 2549.25,
            'bakiye' => 2450.75,
        ]);

        Payment::create([
            'user_id' => $musteri->id,
            'tarih' => now()->subDays(10),
            'odeme_turu' => 'Havale/EFT',
            'aciklama' => 'Ziraat Bankası havalesi',
            'tutar' => 2549.25,
            'durum' => 'onaylandi',
        ]);

        unset($admin);
    }
}
