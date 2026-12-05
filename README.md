# Kadran Yükleyici

Huawei Watch GT 5 (ve 466×466 ekranlı benzer saatler) için kadran tasarlayıp **Huawei Health olmadan**
doğrudan saate yükleyen Android uygulaması.

- 1 deneme kadranı + 3 hazır kadran (Büyük Saat, Klasik analog, Minimal)
- Arka plan (düz renk, geçiş, kendi fotoğrafın), rakam/ibre rengi, vurgu rengi, yazı tipi, tarih
- Telefondaki hazır `.hwt` dosyalarını da yükleyebilir
- Koyu mod, 6 dil (Türkçe, İngilizce, Rusça, Özbekçe, Çince, Korece)

## Önemli

- Saatin yazılımı **HarmonyOS 6.1 veya sonrasıysa** Huawei sadece kendi mağazasındaki kadranları kabul ediyor;
  bu durumda yükleme çalışmaz. Saatin otomatik güncellemesini kapalı tut.
- İlk önce **Deneme kadranı**nı yükle. O görünürse diğerleri de büyük ihtimalle çalışır.

## Nasıl derleniyor

Telefondan iş görmek için her şey GitHub Actions'ta derlenir (`.github/workflows/build.yml`):

1. [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge)'in sabit bir sürümü indirilir
   (saatle Bluetooth üzerinden konuşan kısım ondan gelir).
2. `overlay/` klasörü üstüne kopyalanır (bizim ekranlarımız, kadran üreticisi, simge, metinler).
3. `tools/patch.py` paket adını `com.matali.kadran` yapar ve açılış ekranını değiştirir.
4. APK derlenir ve **Releases** sayfasına konur.

İmza: `KADRAN_KEYSTORE_B64`, `KADRAN_KEYSTORE_PASS` (ve isteğe bağlı `KADRAN_KEY_ALIAS`) gizli anahtarları
tanımlıysa onlar kullanılır; yoksa `signing/test.keystore` deneme anahtarıyla imzalanır.

## Lisans ve teşekkür

- Gadgetbridge tabanlıdır, bu yüzden **AGPL-3.0** lisanslıdır (bkz. `LICENSE`).
- `.hwt` / `watchface.bin` biçimi bilgisi
  [404foundOwO/huawei-watchface-editor](https://github.com/404foundOwO/huawei-watchface-editor) (MIT)
  çalışmasındaki notlara dayanır.
