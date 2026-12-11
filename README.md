# PurePulse

Reklamsız, takipsiz, gereksiz özelliksiz (zero-slop) Android kalp atış hızı (BPM) ve HRV ölçüm uygulaması.

## Özellikler

- **Çift Ölçüm Motoru:**
  - **Donanım Nabız Sensörü:** Samsung Galaxy S10+ arka HRM sensörü (`TYPE_HEART_RATE`, `TYPE_HEART_BEAT`, `65561`/`65562` ham HRM) varsa doğrudan sensörle ölçüm yapar.
  - **Kamera + Flaş PPG:** Dahili nabız sensörü olmayan cihazlarda otomatik olarak arka kamera + flaş ile optik nabız (PPG) ölçümüne geçer. Mod seçici ile manuel olarak da seçilebilir.
- **HRV ve Stres Tahmini:**
  - Gerçek zamanlı **RMSSD (ms)**, **SDNN (ms)**, **pNN50 (%)** ve HRV tabanlı **Stres Tahmini (0–100)** hesaplar.
  - Canlı PPG / nabız dalga formu grafiği gösterir.
- **Root İzin Yardımcısı:**
  - Rootlu Samsung Galaxy S10+ gibi cihazlarda uygulama içinden tek dokunuşla `su -c "pm grant <paket> android.permission.BODY_SENSORS"` komutunu çalıştırıp sensör listesini tanılar.
- **Yerel Geçmiş & CSV Dışa Aktarım:**
  - Tüm ölçümler cihazda yerel SQLite veritabanında tutulur, internet izni bile istemez. İstenirse CSV olarak paylaşılabilir.

> **Not:** Tıbbi cihaz değildir; ölçümler yalnızca bilgilendirme amaçlıdır.

## İndirme ve Derleme

En güncel imzalı APK'yı GitHub **Releases** veya **Actions** sekmesinden indirebilirsiniz.

Manuel derlemek için:
```bash
gradle assembleRelease
```
