# PS5 Altyazı (PS Remote Play ekran üstü çeviri)

## APK nasıl çıkar
1. Android Studio'yu kur.
2. `PS5Altyazi` klasörünü aç ve Gradle Sync'in tamamlanmasını bekle.
3. Build > Build Bundle(s) / APK(s) > Build APK(s).
4. APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Kullanım
1. Uygulamaya üstte gösterme iznini ver.
2. İlk çalıştırmada ML Kit çeviri modeli indirilir.
3. Oyunu seç, yazı alanını belirle ve Başlat'a bas.
4. Android ekran paylaşımında Tüm ekran'ı seç.
5. PS Remote Play'i aç. Altyazı kutusunu OCR ile taranan alanın dışında tut.

## Yerel oyun paketi entegrasyonu
RDR2 ve Elden Ring için GameTranslator Android kaynak kodundaki Kotlin paket okuyucu/eşleştirme çekirdeği bu projeye aktarıldı:
- `core/GamePacks.kt`: akışlı paket yükleme, hash anahtarı ve paket seçimi.
- `core/PackJson.kt`: JSON paketini akışlı okuma.
- `core/PackFuzzy.kt`: OCR hatalarına toleranslı Bloom/fuzzy eşleştirme.
- `core/SubtitleSegmenter.kt`: satır, konuşmacı etiketi ve cümle parçalama; `PackLookup` burada.
- `core/PackTranslation.kt`: oyun paketi eşleştirme zinciri.
- `core/OcrNoise.kt` ve `core/TextMatch.kt`: OCR temizliği ve metin karşılaştırma altyapısı.

Paketler `app/src/main/assets/packs/` içinde gzip'li olarak bulunur:
- `red-dead-redemption-2.json.gz` — 195.430 tam kayıt + 10.832 bölüm.
- `elden-ring.json.gz` — 37.951 tam kayıt + 5.035 bölüm.

Seçilen oyun paketi bulanık eşleştirme için sabitlenir; böylece RDR2 ve Elden Ring arasında rastgele çapraz eşleşme yapılmaz. Yerel eşleşme başarılıysa Gemini/ML Kit'e gitmeden Türkçe metin gösterilir.

## Fontlar
- `assets/fonts/rdr2-chinese-rocks.ttf`
- `assets/fonts/elden-ring-agmena-pro-book.ttf`

## Bilinen sınırlar
- Android'in ekran yakalama izni ve PS Remote Play'in görüntüyü paylaşmaya izin vermesi gerekir. Remote Play siyah görüntü verirse OCR çalışmaz.
- Bu sürüm hâlâ sabit konumlu overlay kullanır; OCR kutusunun koordinatlarına göre otomatik hizalama henüz eklenmedi.
- OCR satırlarının aynı metne kararlı hâle gelmesi için mevcut basit tekrar kontrolü kullanılır; gelişmiş tipwriter/çok satırlı stabilizasyon henüz CaptureService'e bağlanmadı.
- Gemini model adı ve API yanıtı için ayrıntılı tanılama ekranı henüz eklenmedi. API anahtarı SharedPreferences içinde tutulur; güvenli depolama iyileştirmesi gerekir.
- Android Studio derlemesi bu çalışma ortamında doğrulanmadı. Bu ZIP kaynak projesidir, hazır APK değildir.

## Çeviri sırası
1. Seçili oyunun yerel paketi (tam + fuzzy eşleştirme)
2. Gemini API
3. ML Kit

Kullanılan kaynak bildirimde gösterilir; tekrarlanan cümleler bellekteki önbellekten sunulur.

## Lisans ve atıf
Aktarılan GameTranslator çekirdek dosyaları kendi kaynak dosyalarında belirtilen AGPL-3.0 lisans/atıf koşullarına tabidir. Ayrıntı için `LICENSE-GameTranslator-AGPL-3.0.txt` dosyasına bak.


## Tarama modları

- **Tam ekran çeviri modu kapalı:** OCR yalnızca kullanıcının seçim karesiyle belirlediği alanı tarar.
- **Tam ekran çeviri modu açık:** OCR tüm ekranı tarar; seçim karesi dikkate alınmaz.
- Çeviri kutusunun konumu kullanıcı tarafından görünüm ayarlarından belirlenir; OCR koordinatına otomatik taşınmaz.
- Oyun içi `R2` gibi kontrol simgelerinin gerçek görselle değiştirilmesi için ilgili simge görselleri ayrıca sağlanmalıdır.


## Windows 7 kullanarak GitHub üzerinden APK derleme

Bu proje Windows 7 üzerinde yerel Android Studio derlemesine bağlı değildir. APK, GitHub Actions'ın Ubuntu sunucusunda oluşturulur.

1. ZIP'i bilgisayara çıkarın.
2. GitHub'da boş bir repository oluşturun.
3. ZIP içindeki `PS5Altyazi` klasörünün **içeriğini** repository'nin köküne yükleyin (klasörü ikinci kez iç içe koymayın). `.github/workflows/build.yml` dosyası da yüklenmiş olmalı.
4. Repository'de **Actions** sekmesini açın.
5. **APK derle** iş akışını seçip **Run workflow** düğmesine basın.
6. İşlem başarılı olunca çalışmanın altındaki **Artifacts** bölümünden `app-debug` dosyasını indirin. ZIP'i açıp `app-debug.apk` dosyasını Android cihaza aktarın.

Her `push` işleminde de otomatik derleme başlar. İlk derleme birkaç dakika sürebilir.

## Tarama modlarının davranışı

- **Tam ekran çeviri modu açık:** OCR, ekranın tamamını tarar.
- **Tam ekran çeviri modu kapalı:** OCR yalnızca seçim karesini tarar; alan, uygulama bildirimindeki **Alan seç** eylemiyle çizilir.
- Her iki modda da çevrilmiş metin, uygulamadaki **Dikey konum** ve **Kutu genişliği** ayarlarıyla belirlenen tek sabit çeviri kutusunda gösterilir. Bu mod, her metin satırını ayrı ayrı kendi orijinal koordinatına yerleştirmez.
- Oyun profili kaydı; tarama modu, seçim karesi, yazı tipi seçimi ve görünüm ayarlarını oyun bazında saklar. **Bu oyunun ayarlarını kaydet** düğmesiyle kaydedilebilir; uygulama kapanırken de otomatik kaydedilir.

Not: Kaynak kodun GitHub Actions üzerinde derlenmesi hedeflenmiştir. Gerçek Android cihaz ve PS5 Remote Play üzerinde OCR yakalama/çeviri davranışı ayrıca test edilmelidir.
