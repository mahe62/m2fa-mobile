# OTPView (m2FA)

Aplikasi Authenticator Android pribadi yang berjalan **100% offline** untuk menyimpan, menampilkan, mengimpor, dan mengekspor kode OTP (**TOTP** & **HOTP**), termasuk kompatibilitas migrasi **Google Authenticator** (`otpauth-migration://`).

## Fitur Utama

- **100% Offline**: Izin `INTERNET` diblokir secara eksplisit di `AndroidManifest.xml` (`tools:node="remove"`).
- **Dukungan OTP**: TOTP dan HOTP (algoritma SHA-1, SHA-256, SHA-512; 6–8 digit).
- **Impor & Ekspor Google Authenticator**:
  - Memindai QR `otpauth://` maupun `otpauth-migration://` (multi-batch) menggunakan **CameraX** + **ML Kit Barcode Scanning**.
  - Pratinjau impor dengan deteksi duplikat berbasis kunci dedup kriptografis (`CryptoBox.computeDedupKey`).
  - Ekspor akun terpilih kembali ke QR migrasi (dibuat dengan **ZXing**).
- **Keamanan Vault**:
  - Kunci enkripsi (KEK) dikelola oleh **Android Keystore** dan DEK untuk mengenkripsi secret di database lokal (**Room**).
  - Kunci aplikasi biometrik / kredensial perangkat (**AndroidX Biometric**).
  - `allowBackup="false"` dan aturan ekstraksi data ketat.
  - Backup terenkripsi berbasis password (`BackupCodec`) dan layar pemulihan data (*Data Recovery*).
- **Antarmuka Modern**: Dibangun dengan **Jetpack Compose** & **Material 3**.

## Spesifikasi Teknis

| Komponen | Versi / Detail |
| --- | --- |
| Application ID | `com.m2fa.otpview` |
| `minSdk` / `targetSdk` / `compileSdk` | `26` / `35` / `35` |
| JDK | Java 17 |
| Android Gradle Plugin (AGP) | `8.7.3` |
| Kotlin / KSP | `2.0.21` / `2.0.21-1.0.28` |
| Compose BOM | `2024.12.01` |
| Room | `2.6.1` |
| CameraX | `1.4.1` |
| ML Kit Barcode | `18.3.1` |
| ZXing Core | `3.5.3` |

## Struktur Proyek

```text
app/src/main/java/com/m2fa/otpview/
├── crypto/      # Enkripsi vault, Android Keystore, BackupCodec
├── data/        # Room database, DAO, entity, repository, preferences
├── migration/   # Parser & builder protobuf otpauth-migration, QR generator
├── otp/         # Generator TOTP/HOTP & builder URI otpauth://
├── scan/        # Decoder QR & manajemen sesi scan
├── security/    # AppLockManager (biometrik), ClipboardHelper, TimeUtils
└── ui/          # Layar Jetpack Compose (lock, list, scan, import, export, recovery, settings)
```

## Prasyarat

- **JDK 17**
- **Android SDK** (API 35) dan `ANDROID_HOME` terkonfigurasi
- **Android Studio** (opsional, direkomendasikan) atau CLI Gradle + `adb`
- Perangkat Android (API 26+) atau emulator

## Cara Build

### 1. Debug APK

```bash
./gradlew assembleDebug
```

Hasil build berada di:
`app/build/outputs/apk/debug/app-debug.apk`

### 2. Release APK (dengan Keystore)

Konfigurasi signing release membaca file `keystore.properties` (sudah diabaikan oleh `.gitignore`). Jika file tersebut belum ada, APK release akan dihasilkan dalam kondisi **unsigned**.

1. **Buat keystore baru** (simpan di tempat aman dan jangan di-commit):
   ```bash
   keytool -genkeypair -v \
     -keystore release.jks \
     -alias m2fa \
     -keyalg RSA \
     -keysize 2048 \
     -validity 10000
   ```
2. **Salin template konfigurasi**:
   ```bash
   cp keystore.properties.example keystore.properties
   ```
3. **Edit `keystore.properties`** sesuai keystore Anda:
   ```properties
   storeFile=release.jks
   storePassword=PASSWORD_KEYSTORE_ANDA
   keyAlias=m2fa
   keyPassword=PASSWORD_KEY_ANDA
   ```
4. **Jalankan build release**:
   ```bash
   ./gradlew assembleRelease
   ```

Hasil build berada di:
`app/build/outputs/apk/release/app-release.apk`

## Cara Install ke Perangkat

Pastikan perangkat Android sudah mengaktifkan **USB Debugging** dan terdeteksi oleh `adb devices`.

- **Install Debug langsung via Gradle**:
  ```bash
  ./gradlew installDebug
  ```
- **Install APK Release via ADB**:
  ```bash
  adb install -r app/build/outputs/apk/release/app-release.apk
  ```
- Atau salin file `.apk` ke perangkat Android lalu buka melalui File Manager untuk menginstal secara manual.

## Menjalankan Pengujian

- **Unit test**:
  ```bash
  ./gradlew test
  ```
- **Instrumented test** (memerlukan emulator/perangkat terhubung):
  ```bash
  ./gradlew connectedAndroidTest
  ```

## Catatan Keamanan

- **Jangan pernah commit** `keystore.properties`, `*.jks`, `*.keystore`, atau `local.properties` ke repositori.
- File-file tersebut sudah otomatis dikecualikan di [.gitignore](.gitignore).
- Backup data akun Anda secara berkala menggunakan fitur **Backup Terenkripsi** di dalam aplikasi karena `allowBackup` dinonaktifkan.

## Lisensi

Proyek ini dilisensikan di bawah **MIT License**. Lihat file [LICENSE](LICENSE) untuk detail selengkapnya.
