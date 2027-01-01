# Air Mouse (telefon + Wear OS saat)

Telefonu veya saati **Bluetooth fare, klavye ve medya kumandasına** çevirir.
Bilgisayara / telefona / tablete / TV'ye program kurmak gerekmez.

## İndir
- Telefon: https://github.com/Gokhanrgn34/airmouse/releases/latest/download/airmouse-telefon.apk
- Saat: https://github.com/Gokhanrgn34/airmouse/releases/latest/download/airmouse-saat.apk

## Kamerayla el kontrolü (telefon, "Kamera" sekmesi)
| Hareket | İşlev |
|---|---|
| İşaret parmağı (ya da açık el) | İmleç |
| Baş + işaret parmağı | Sol tık, tutarsan sürükle |
| Baş + orta | Sağ tık |
| Baş + yüzük | Çift tık |
| İki parmak (✌) | Kaydırma |
| Baş + işaret + serçe açık, baş-işaret aç/kapa | Yakınlaştır / uzaklaştır |
| Yumruk | Duraklat (elini yeniden konumlandır) |
| Başparmak yukarı | Oynat / duraklat |
| Açık eli hızlı savur (ayarlardan açılır) | Ok tuşları / görev görünümü / masaüstü |

## Elle bu telefonu kontrol (arka planda)
Erişilebilirlik iznini açın, "Kamera" sekmesinde "BU TELEFONU elle kontrol et" düğmesine basın.
Telefon dik durmalı. 🤙 (yalnız serçe parmak) geri; açık eli savurmak kaydırır / son uygulamalar / ana ekran.
Durdurmak için bildirimdeki "Durdur".

## İlk bağlantı
1. Uygulamayı açın, Bluetooth iznini verin, "Cihazlar" > "Yeni cihaz eşleştir".
2. Bilgisayarda / diğer telefonda Bluetooth > yeni cihaz ekle > telefonunuzu (veya saatinizi) seçin.
3. Daha önce eşleşmiş cihazlarda bağlanmazsa eşleşmeyi iki tarafta da silip 1-2'yi tekrarlayın.

Bağlantı arka planda bildirimle korunur; kapatmak için bildirimdeki "Kapat"a basın.

## Saatten kendi telefonunu kontrol
1. Telefonda Air Mouse > Ayar > "Saatten bu telefonu kontrol: izni aç" > Air Mouse'u açın.
   Android "kısıtlanmış ayar" derse: telefon Ayarlar > Uygulamalar > Air Mouse > ⋮ > Kısıtlanmış ayarlara izin ver.
2. Saatte Air Mouse > Cihaz bağla > "📱 Kendi telefonum".

Telefon ve saat APK'ları aynı sürümden kurulmalıdır (aynı imza gerekir).

## Saate kurulum
Saatte: Ayarlar > Saat hakkında > Yazılım bilgisi > "Yazılım sürümü"ne 7 kez dokunun >
Geliştirici seçenekleri > ADB hata ayıklama + Kablosuz hata ayıklama.
Telefonda "Wear Installer 2" gibi bir uygulamayla `airmouse-saat.apk` dosyasını gönderin.

## İmza
İmza anahtarı repoda tutulmaz. GitHub > Settings > Secrets and variables > Actions altında
`KEYSTORE_BASE64` ve `KEYSTORE_PASSWORD` olarak saklanır. Her derleme aynı imzayı kullandığı için
güncelleme eski sürümün üstüne kurulur. Anahtarın bir yedeğini güvenli yerde saklayın.
