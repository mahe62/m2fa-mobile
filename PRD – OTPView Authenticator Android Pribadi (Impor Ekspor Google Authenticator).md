# PRD – OTPView: Authenticator Android Pribadi

Versi 1.0 · Pemilik: Mul · Status: Siap dikembangkan · Platform: Android (Kotlin + Jetpack Compose)

*Nama kerja 'OTPView' hanya placeholder.*

## 1. Ringkasan

OTPView adalah aplikasi Android pribadi untuk **menampilkan kode OTP (TOTP/HOTP)** seperti Google Authenticator. Aplikasi **tidak menyediakan input manual**: akun hanya bisa masuk lewat **pindai QR 'Transfer accounts' dari Google Authenticator** (`otpauth-migration://`). Pemindaian bersifat inkremental: saat ada akun baru di Google Authenticator, cukup ekspor lagi dan aplikasi hanya menambahkan akun yang **belum ada**. Aplikasi juga bisa **ekspor kembali ke format Google Authenticator** dan **menghapus akun**.

Tujuan utama kualitas: **stabil, ringan, offline total, dan tidak rusak saat ganti HP / restore backup** (masalah Android Keystore).

## 2. Masalah & Latar Belakang

- Google Authenticator tidak nyaman sebagai satu-satunya salinan; ganti HP berulang butuh proses transfer yang jelas.
- Aplikasi 2FA lain umumnya berat, berisi iklan/telemetri, atau tidak mengimpor semua akun secara inkremental.
- Penyimpanan secret berbasis Keystore terkenal bermasalah: setelah restore backup/pindah HP, data terenkripsi ikut terpulihkan tetapi **kunci Keystore tidak**, sehingga data tak bisa didekripsi. Desain ini harus menghindarinya sejak awal.

## 3. Sasaran & Non-Sasaran

### Sasaran

1. Menampilkan kode OTP akurat (RFC 6238 / RFC 4226) dengan hitung mundur halus.
2. Impor dari QR migrasi Google Authenticator, **multi-QR (batch)**, **hanya menambah yang belum ada**.
3. Ekspor ke QR format Google Authenticator (fleksibel: pilih akun, bisa banyak QR).
4. Hapus akun dengan aman.
5. Ketahanan data saat ganti HP: tidak ada skenario 'data korup tanpa jalan keluar'.
6. APK kecil (target ≤ 6 MB), tanpa izin INTERNET, tanpa iklan/analitik.

### Non-Sasaran (v1)

- Input manual secret / pindai `otpauth://` tunggal (bisa jadi opsi v1.1).
- Sinkronisasi cloud, akun pengguna, multi-device realtime.
- Edit akun, folder/tag, widget, Wear OS, iOS.
- Steam Guard & algoritma MD5.

## 4. Pengguna & Use Case

Pengguna tunggal (pemilik). Skenario utama:

| # | Skenario | Hasil |
| --- | --- | --- |
| U1 | Pertama kali memakai app | Ekspor dari Google Authenticator → pindai semua QR → akun tampil |
| U2 | Menambah akun baru di Google Authenticator | Ekspor ulang → pindai → hanya akun baru yang ditambahkan |
| U3 | Login situs | Buka app (biometrik) → lihat kode → ketuk salin |
| U4 | Ganti HP | Pulihkan dari berkas backup terenkripsi, atau pindai ulang dari Google Authenticator |
| U5 | Akun tidak dipakai lagi | Hapus akun dengan konfirmasi |
| U6 | Memindahkan akun ke Google Authenticator | Ekspor → tampil QR → pindai di Google Authenticator |

## 5. Keputusan Kunci

| Topik | Keputusan | Alasan |
| --- | --- | --- |
| Sumber kebenaran | Google Authenticator + berkas backup terenkripsi | App ini 'viewer'; selalu ada jalur pemulihan tanpa Keystore |
| Enkripsi secret | Envelope encryption: **DEK** AES-256-GCM acak, dibungkus kunci Keystore (tanpa auth-binding) | Tidak bergantung `EncryptedSharedPreferences` / `AndroidKeysetManager` |
| Backup Android | **Dikecualikan total** (`allowBackup=false` + rules) | Mencegah ciphertext terpulihkan tanpa kunci Keystore |
| Kunci Keystore | Tanpa `setUserAuthenticationRequired` dan tanpa StrongBox | Tidak invalid saat sidik jari/PIN berubah; StrongBox bermasalah di sebagian merek |
| Biometrik | Hanya sebagai **pintu aplikasi** (tanpa CryptoObject) | Kunci tidak terikat biometrik sehingga tidak 'hilang' |
| Library kripto | `javax.crypto` bawaan (Tink opsional) | Menekan ukuran & titik gagal; Tink dipakai hanya jika ingin primitif AEAD-nya |
| Parsing protobuf | Parser minimal buatan sendiri (\~80 baris) | Hindari library protobuf (hemat ukuran), skema kecil & stabil |

## 6. Kebutuhan Fungsional

Prioritas: P0 wajib, P1 penting, P2 opsional.

### 6.1 Daftar & Tampilan OTP

| ID | Kebutuhan | Prio |
| --- | --- | --- |
| F-01 | Daftar akun: issuer, nama akun, kode (dikelompokkan `123 456`), sisa waktu | P0 |
| F-02 | Cincin/progress hitung mundur per periode (default 30 dtk), halus 60 FPS; merah ≤ 5 dtk | P0 |
| F-03 | Kode diperbarui otomatis tepat di batas periode (berbasis waktu sistem) | P0 |
| F-04 | Dukung TOTP: SHA1/SHA256/SHA512, 6 & 8 digit, periode sesuai data impor | P0 |
| F-05 | Dukung HOTP: ketuk tombol 'kode berikutnya', counter bertambah atomik & tersimpan | P1 |
| F-06 | Ketuk kode = salin ke clipboard; ditandai sensitif; dibersihkan otomatis setelah 30 dtk | P0 |
| F-07 | Pencarian (issuer/nama) | P1 |
| F-08 | Tampilkan kode berikutnya kecil saat sisa waktu ≤ 5 dtk | P2 |
| F-09 | Peringatan jika 'Tanggal & waktu otomatis' mati (kode bisa salah) | P0 |
| F-10 | Urutan daftar: sesuai urutan impor; tahan-tekan untuk geser urutan | P2 |

### 6.2 Impor dari Google Authenticator

| ID | Kebutuhan | Prio |
| --- | --- | --- |
| I-01 | Pindai QR `otpauth-migration://offline?data=...` dengan kamera | P0 |
| I-02 | Dukung **batch**: baca `batch_size`, `batch_index`, `batch_id`; tampilkan 'QR 2 dari 3'; abaikan QR duplikat dalam sesi | P0 |
| I-03 | **Deteksi duplikat**: akun dengan secret (+ tipe) yang sudah ada ditandai 'Sudah ada' dan tidak diimpor | P0 |
| I-04 | Layar pratinjau sebelum simpan: daftar Baru (tercentang) vs Sudah ada (nonaktif); tombol 'Impor N akun' | P0 |
| I-05 | Simpan dalam satu transaksi database (semua-atau-tidak) | P0 |
| I-06 | Pesan jelas bila QR bukan format migrasi (mis. `otpauth://` biasa) | P0 |
| I-07 | Impor dari gambar (screenshot/galeri) | P2 |
| I-08 | Ringkasan hasil: 'Ditambahkan 3, dilewati 12 (sudah ada)' | P0 |

### 6.3 Ekspor

| ID | Kebutuhan | Prio |
| --- | --- | --- |
| E-01 | Ekspor ke QR format migrasi Google Authenticator; pilih semua/sebagian akun | P0 |
| E-02 | Otomatis dipecah menjadi beberapa QR (maks ±7 akun/QR) dengan navigasi 'Berikutnya' | P0 |
| E-03 | Wajib autentikasi ulang; layar `FLAG_SECURE`; peringatan 'QR berisi secret asli' | P0 |
| E-04 | **Backup terenkripsi** (berkas `.otpbak`) dengan kata sandi buatan pengguna, disimpan via Storage Access Framework | P0 |
| E-05 | **Pulihkan dari backup** (hanya menambah yang belum ada, aturan duplikat sama dengan I-03) | P0 |

### 6.4 Hapus

| ID | Kebutuhan | Prio |
| --- | --- | --- |
| D-01 | Hapus satu akun (tahan-tekan → menu → Hapus) | P0 |
| D-02 | Dialog konfirmasi: sebut issuer + nama; peringatan 'Pastikan Anda masih bisa masuk ke layanan tersebut' | P0 |
| D-03 | Hapus banyak (mode pilih) | P1 |
| D-04 | Penghapusan permanen: baris dihapus + `secure_delete` SQLite aktif | P0 |

### 6.5 Keamanan Aplikasi

| ID | Kebutuhan | Prio |
| --- | --- | --- |
| S-01 | Kunci aplikasi: biometrik atau PIN/pola perangkat saat dibuka & setelah timeout | P0 |
| S-02 | Timeout kunci otomatis (langsung / 30 dtk / 1 mnt / 5 mnt), default 1 menit | P1 |
| S-03 | `FLAG_SECURE` di semua layar berisi kode/QR; pratinjau Recents disembunyikan | P0 |
| S-04 | Tanpa izin INTERNET, tanpa analitik, tanpa log berisi secret/kode | P0 |

## 7. Alur Pengguna

**Impor inkremental (inti aplikasi)**

1. Di Google Authenticator: menu → *Transfer accounts* → *Export accounts* → pilih akun → QR tampil.
2. Di OTPView: tombol **+** → *Pindai dari Google Authenticator*.
3. Kamera membaca QR. Jika batch > 1, app meminta QR berikutnya ('Pindai QR 2 dari 3') sampai lengkap, atau pengguna menekan *Selesai*.
4. Layar pratinjau: akun baru tercentang, akun yang sudah ada abu-abu 'Sudah ada'.
5. Ketuk **Impor N akun** → disimpan → kembali ke daftar dengan ringkasan.

Mengulang langkah yang sama kapan pun ada akun baru: tidak perlu menghapus apa pun, tidak ada duplikat.

**Ganti HP**

- Jalur A (cepat): di HP lama *Ekspor → Backup terenkripsi* → pindahkan berkas → di HP baru *Pulihkan dari backup* + kata sandi.
- Jalur B (tanpa berkas): di HP baru pindai ulang dari Google Authenticator (Alur impor di atas).
- Jika data lokal tak terbaca (lihat §9), aplikasi menampilkan layar pemulihan yang menawarkan kedua jalur ini.

## 8. Spesifikasi Teknis

### 8.1 Stack

| Lapisan | Pilihan |
| --- | --- |
| Bahasa/UI | Kotlin, Jetpack Compose (Material 3), Navigation Compose |
| Arsitektur | MVVM + Repository, satu `Activity`, `StateFlow`, Coroutines |
| OTP | `javax.crypto.Mac` (HmacSHA1/256/512) |
| Database | Room (SQLite) |
| Enkripsi | Android Keystore (AES-256-GCM) membungkus DEK; `javax.crypto` untuk enkripsi kolom |
| Pemindai | CameraX + ML Kit Barcode Scanning **unbundled** (Google Play Services); cadangan: ZXing-core jika perangkat tanpa GMS |
| Kunci aplikasi | `androidx.biometric:biometric` |
| Build | AGP terbaru, R8 + resource shrinking, `minSdk 26`, `targetSdk` terbaru |
| DI | Manual (tanpa Hilt) agar ringan |

Catatan: tambahkan `<meta-data android:name='com.google.mlkit.vision.DEPENDENCIES' android:value='barcode_ui'/>` agar model diunduh saat instalasi, bukan saat pemindaian pertama.

### 8.2 Perhitungan OTP

```
TOTP: counter = floor(unixTimeSeconds / period)
HOTP: counter dari database
hmac   = HMAC(algorithm, secret, counter sebagai 8 byte big-endian)
offset = hmac[last] & 0x0F
bin    = ((hmac[offset] & 0x7F) << 24) | (hmac[offset+1] << 16) | (hmac[offset+2] << 8) | hmac[offset+3]
otp    = bin mod 10^digits, di-pad nol di kiri
```

- Gunakan `System.currentTimeMillis()`; hitung ulang hanya saat batas periode terlewati (satu ticker bersama untuk seluruh daftar, disejajarkan ke batas detik).
- `Mac` instance dibuat per perhitungan (tidak dibagi antar thread). Array secret di-`fill(0)` setelah dipakai.
- Cincin hitung mundur digambar di `Canvas`; animasi memakai satu sumber waktu (`withFrameNanos`) agar semua item sinkron.

### 8.3 Format Migrasi Google Authenticator

URI: `otpauth-migration://offline?data=<base64 URL-encoded>`. Payload adalah protobuf:

```
message MigrationPayload {
  enum Algorithm  { ALGORITHM_UNSPECIFIED=0; SHA1=1; SHA256=2; SHA512=3; MD5=4; }
  enum DigitCount { DIGIT_COUNT_UNSPECIFIED=0; SIX=1; EIGHT=2; }
  enum OtpType    { OTP_TYPE_UNSPECIFIED=0; HOTP=1; TOTP=2; }
  message OtpParameters {
    bytes secret=1; string name=2; string issuer=3;
    Algorithm algorithm=4; DigitCount digits=5; OtpType type=6; int64 counter=7;
  }
  repeated OtpParameters otp_parameters=1;
  int32 version=2; int32 batch_size=3; int32 batch_index=4; int32 batch_id=5;
}
```

Aturan parsing:

- Ambil parameter `data` memakai `Uri.getQueryParameter` (otomatis URL-decode). Bila ada spasi, ganti kembali ke `+` sebelum Base64-decode.
- Gunakan `Base64.decode(…, DEFAULT)`; toleransi padding.
- Nilai `UNSPECIFIED`: algoritma → SHA1, digit → 6, tipe → TOTP; **MD5 ditolak** dengan pesan jelas. Periode TOTP tidak ada di payload → **30 dtk**.
- Normalisasi label: jika `name` berawalan `issuer:` buang awalan itu; `trim()` semua teks.
- Tolak payload yang secret-nya kosong; jangan crash pada field tak dikenal (lewati sesuai wire type).
- Parser harus punya batas ukuran (mis. 64 KB) dan tidak melempar exception tak tertangani — kembalikan `Result`.

### 8.4 Model Data (Room)

Tabel `accounts`:

| Kolom | Tipe | Keterangan |
| --- | --- | --- |
| id | TEXT (UUID) PK |  |
| issuer | TEXT | teks biasa (tidak rahasia) |
| name | TEXT |  |
| secret\_enc | BLOB | `nonce(12) ‖ ciphertext ‖ tag(16)`; AAD = `id` |
| dedup\_key | TEXT UNIQUE | `HMAC-SHA256(dedupKey, type ‖ secret)` hex; lihat catatan |
| type | INTEGER | 1 HOTP / 2 TOTP |
| algorithm | INTEGER | 1/2/3 |
| digits | INTEGER | 6 / 8 |
| period | INTEGER | default 30 |
| counter | INTEGER | untuk HOTP |
| sort\_order | INTEGER |  |
| created\_at | INTEGER | epoch ms |

Catatan `dedup_key`: jangan simpan hash polos dari secret. Gunakan HMAC dengan sub-kunci turunan dari DEK (`HKDF`/HMAC dari DEK dengan label tetap) sehingga tidak bisa ditebak tanpa DEK. Tabel `meta` menyimpan `schema_version` dan **canary** (nilai tetap yang dienkripsi dengan DEK) untuk tes kesehatan kunci saat startup. Aktifkan `PRAGMA secure_delete=ON`, migrasi Room dengan skema ter-ekspor (`exportSchema=true`).

### 8.5 Enkripsi & Manajemen Kunci

1. **Kunci pembungkus (KEK)**: AES-256-GCM di Android Keystore, alias `otpview_kek_v1`; `setRandomizedEncryptionRequired(true)`; **tanpa** auth-binding; **tanpa** StrongBox.
2. **DEK**: 32 byte acak (`SecureRandom`), dibuat sekali, dibungkus KEK dan disimpan di `noBackupFilesDir/dek.bin` (format: versi ‖ nonce ‖ ciphertext ‖ tag).
3. Secret tiap akun dienkripsi dengan DEK (AES-256-GCM, nonce acak 12 byte per operasi, AAD = id akun).
4. DEK di memori hanya selama aplikasi terbuka; dihapus saat proses mati (tidak dicache ke disk).
5. Rotasi: field versi di semua blob (`v1`) memungkinkan migrasi algoritma di masa depan.

### 8.6 Format Berkas Backup (`.otpbak`)

```
magic 'OTPB' | version(1) | kdf_id | iterations(4B) | salt(16B) | nonce(12B) | ciphertext+tag
kunci  = PBKDF2-HMAC-SHA256(kata_sandi, salt, ≥600.000 iterasi) → 256 bit
isi    = JSON/biner berisi daftar akun (secret mentah, issuer, name, tipe, algoritma, digit, periode, counter)
AAD    = seluruh header sebelum nonce
```

- Kata sandi minimal 12 karakter, dengan indikator kekuatan; konfirmasi diketik dua kali.
- Peringatan eksplisit: **kata sandi hilang = backup tidak bisa dibuka**.
- Tidak ada rahasia dalam nama berkas; ekstensi/MIME kustom. Disimpan lewat `ACTION_CREATE_DOCUMENT`, dibaca lewat `ACTION_OPEN_DOCUMENT` (tanpa izin storage).
- Berkas backup **tidak bergantung Keystore**, sehingga portabel antar HP.

### 8.7 Pemindai QR

- CameraX `ImageAnalysis` (`STRATEGY_KEEP_ONLY_LATEST`) + ML Kit `BarcodeScanner` format `QR_CODE` saja.
- Izin `CAMERA` diminta kontekstual (saat membuka pemindai), dengan layar penjelasan bila ditolak; tidak crash jika ditolak permanen (arahkan ke Pengaturan).
- Debounce hasil identik; haptic saat QR sah terbaca; matikan analyzer setelah diproses.
- Jika layanan Google Play tidak tersedia: pakai cadangan ZXing (R8 menjaga ukuran tetap kecil).

### 8.8 Kunci Aplikasi

- `BiometricPrompt` dengan `BIOMETRIC_WEAK | DEVICE_CREDENTIAL` (kompatibel API 26+ dan memungkinkan PIN/pola perangkat).
- **Tanpa `CryptoObject`**: autentikasi hanya membuka UI, tidak menjadi syarat membuka kunci.
- Kunci ulang saat aplikasi di background melebihi timeout; `FLAG_SECURE` aktif.
- Bila perangkat tidak punya kunci layar: tampilkan peringatan dan izinkan lanjut (opsional diblokir di pengaturan).

## 9. Strategi Anti-Bug: Keystore Rusak Setelah Restore / Ganti HP

Akar masalah: berkas database/keyset ikut dipulihkan oleh Auto Backup atau transfer HP, tetapi material kunci Keystore tidak pernah berpindah. Hasilnya: `AEADBadTagException`, `InvalidKeyException`, atau `KeyStoreException` saat dekripsi.

**Lapisan pencegahan**

1. `android:allowBackup="false"`, plus `android:dataExtractionRules` dan `android:fullBackupContent` yang mengecualikan **semua** domain (`<exclude domain='root'/>`, `database`, `sharedpref`, `file`). Database & `dek.bin` juga berada di area yang dikecualikan.
2. Tidak memakai `EncryptedSharedPreferences` maupun `AndroidKeysetManager` (keduanya menyimpan keyset di SharedPreferences yang bisa 'terpulihkan' tanpa master key).
3. KEK tanpa `setUserAuthenticationRequired` → tidak invalid saat biometrik didaftarkan ulang atau PIN diganti.
4. Tanpa StrongBox, tanpa `setUnlockedDeviceRequired`, tanpa `setInvalidatedByBiometricEnrollment`.
5. Satu-satunya sumber data yang berpindah antar HP adalah **berkas backup bersandi** (tidak tergantung Keystore) atau **pindai ulang** dari Google Authenticator.

**Lapisan deteksi & pemulihan**

1. Saat startup, jalankan *health check*: (a) alias KEK ada, (b) `dek.bin` terbuka, (c) canary di tabel `meta` terdekripsi benar.
2. Bila gagal, status = `KEY_LOST`. Aplikasi **tidak menghapus apa pun otomatis** dan tidak crash. Tampilkan layar pemulihan:
   - 'Data akun tidak dapat dibuka di perangkat ini (biasanya setelah pemulihan/ganti HP).'
   - Tombol: **Pulihkan dari backup**, **Pindai ulang dari Google Authenticator**, **Mulai dari awal** (hapus data lokal, dengan konfirmasi).
3. Penanganan terpusat: semua `GeneralSecurityException`, `ProviderException`, `KeyStoreException` dari lapisan kripto dibungkus menjadi `CryptoResult.Failure`, tidak pernah dibiarkan naik ke UI sebagai crash.
4. Operasi tulis atomik: DEK baru ditulis ke berkas sementara lalu `rename`; mencegah `dek.bin` setengah tertulis.
5. Pengingat berkala (P2): 'Belum pernah membuat backup' bila ada akun tetapi belum ada backup.

## 10. Spesifikasi UI/UX

| Layar | Isi |
| --- | --- |
| Kunci | Logo, tombol 'Buka dengan biometrik/PIN', otomatis muncul prompt |
| Daftar OTP | Top bar (cari, menu), `LazyColumn` dengan `key = id`; kartu: issuer (tebal), nama (abu), kode besar monospace berkelompok, cincin hitung mundur; FAB **+** |
| Pemindai | Pratinjau kamera, bingkai QR, teks 'QR 1 dari N', tombol senter & Selesai |
| Pratinjau impor | Daftar Baru (centang) dan Sudah ada (abu), ringkasan, tombol **Impor N akun** |
| Ekspor | Pilih akun (pilih semua), tombol Buat QR / Buat Backup |
| Tampilan QR ekspor | QR besar, 'QR 1 dari 3', Berikutnya/Sebelumnya, peringatan keamanan |
| Pemulihan data | Tiga opsi pada §9 |
| Pengaturan | Timeout kunci, tema (sistem/terang/gelap), cara salin, versi |

Prinsip: tema gelap/terang mengikuti sistem, kode berformat besar & kontras tinggi, target sentuh ≥ 48 dp, dukung ukuran font besar, bahasa Indonesia (string di `strings.xml` sehingga mudah ditambah bahasa lain).

## 11. Kebutuhan Non-Fungsional

| Aspek | Target |
| --- | --- |
| Ukuran APK | ≤ 6 MB (R8, shrinkResources, ABI split bila perlu) |
| Startup dingin | ≤ 1 detik hingga daftar tampil (setelah autentikasi) |
| Animasi | 60 FPS (120 FPS pada layar 120 Hz), tanpa jank pada 50 akun |
| Memori | < 100 MB |
| Offline | 100% offline; **tanpa izin INTERNET** |
| Kompatibilitas | Android 8.0 (API 26) ke atas; diuji di minimal 3 merek berbeda (mis. Samsung, Xiaomi, Pixel/lainnya) |
| Keandalan | 0 crash pada alur impor/ekspor/hapus di semua pengujian |
| Privasi | Tidak ada telemetri, tidak ada log secret/kode (rilis) |

## 12. Izin & Manifest

- `android.permission.CAMERA` (runtime). Tidak ada izin lain (tanpa INTERNET, tanpa storage).
- `uses-feature camera required=false` agar tetap terpasang di perangkat tanpa kamera (impor via backup).
- `allowBackup=false`, `dataExtractionRules`, `fullBackupContent` (lihat §9).
- `FLAG_SECURE` diatur di `MainActivity` dan dicabut hanya bila diperlukan (tidak ada kasus di v1).

## 13. Penanganan Error

| Kondisi | Perilaku |
| --- | --- |
| QR bukan migrasi | 'QR ini bukan hasil Export dari Google Authenticator.' |
| QR rusak / data tak terbaca | 'QR tidak valid. Coba pindai ulang dari layar yang lebih terang.' |
| Batch tidak lengkap | Tampilkan 'Baru terbaca 2 dari 3 QR'; boleh impor sebagian atau lanjut pindai |
| Batch dari sesi berbeda (batch\_id beda) | Tanya: mulai sesi baru atau abaikan |
| Semua akun sudah ada | 'Tidak ada akun baru. Semua sudah ada di aplikasi.' |
| Algoritma MD5 / tipe tak dikenal | Lewati akun tersebut, tampilkan di ringkasan |
| Izin kamera ditolak | Penjelasan + tombol ke Pengaturan |
| Kunci/DEK tak terbaca | Layar pemulihan §9 |
| Backup: kata sandi salah / berkas rusak | 'Kata sandi salah atau berkas rusak' (tanpa membedakan) |
| Waktu otomatis mati | Banner permanen di daftar |
| Database gagal migrasi | Jangan hapus; tawarkan backup/ekspor lalu reset terkontrol |

## 14. Rencana Pengujian

**Unit test (wajib lulus sebelum UI):**

- RFC 4226 (HOTP, secret ASCII `12345678901234567890`, 6 digit): counter 0–9 → `755224, 287082, 359152, 969429, 338314, 254676, 287922, 162583, 399871, 520489`.
- RFC 6238 (TOTP, 8 digit), contoh waktu 59 → SHA1 `94287082`, SHA256 `46119246`, SHA512 `90693936`; juga waktu 1111111109 → SHA1 `07081804`. Secret: SHA1 = `12345678901234567890`, SHA256 = `12345678901234567890123456789012`, SHA512 = `1234567890123456789012345678901234567890123456789012345678901234`.
- Parser migrasi: payload nyata 1 akun, banyak akun, batch 3 QR, field tak dikenal, `+` berubah jadi spasi, data terpotong, secret kosong, MD5.
- Pembangkit migrasi (ekspor) → di-parse kembali = identik (round-trip).
- Deteksi duplikat: label berbeda secret sama → duplikat; secret berbeda label sama → akun berbeda.

**Instrumented test:**

- Enkripsi/dekripsi Room, AAD salah → gagal.
- Simulasi `KEY_LOST`: hapus alias Keystore lalu buka app → muncul layar pemulihan, data tidak terhapus otomatis.
- Backup → pulihkan di instalasi bersih; kata sandi salah; berkas dimodifikasi 1 byte (harus gagal).
- Impor inkremental 2 kali berturut-turut tidak menciptakan duplikat.

**Uji manual/lapangan:**

- Ekspor 15+ akun dari Google Authenticator (beberapa QR) → impor penuh; tambah 1 akun → impor ulang → hanya 1 yang masuk.
- **Ekspor dari OTPView → pindai di Google Authenticator** (verifikasi kompatibilitas dua arah).
- Backup & restore antar dua HP berbeda merek; ganti PIN/sidik jari lalu buka app; reboot; mode hemat daya.
- Bandingkan kode dengan Google Authenticator selama ≥ 20 siklus.

## 15. Struktur Proyek (usulan)

```
app/src/main/java/.../
  otp/        TotpGenerator, HotpGenerator, OtpAlgorithm
  migration/  MigrationParser, MigrationBuilder (protobuf manual), MigrationUri
  crypto/     KeyManager (KEK/DEK), CryptoBox (AES-GCM), BackupCodec (.otpbak), CryptoResult
  data/       AccountEntity, AccountDao, AppDatabase, AccountRepository
  scan/       QrScanner (CameraX + ML Kit), ScanSession (batch tracker)
  ui/         list/, scan/, importpreview/, export/, recovery/, settings/, lock/
  security/   AppLockManager, ClipboardHelper
```

## 16. Milestone

| Tahap | Cakupan | Estimasi |
| --- | --- | --- |
| M1 | Modul OTP + seluruh unit test RFC | 2–3 hari |
| M2 | Keystore/DEK, Room terenkripsi, health check, layar pemulihan | 4–5 hari |
| M3 | Parser migrasi + `ScanSession` (batch) + deteksi duplikat + test | 3–4 hari |
| M4 | UI daftar OTP + hitung mundur 60 FPS + salin | 3–4 hari |
| M5 | Pemindai CameraX/ML Kit + pratinjau impor | 3–4 hari |
| M6 | Hapus akun + kunci biometrik + `FLAG_SECURE` | 2 hari |
| M7 | Ekspor QR (pembangun migrasi) + backup/restore `.otpbak` | 4–5 hari |
| M8 | Hardening, uji multi-merek, R8, ukuran APK, rilis | 3–4 hari |

## 17. Risiko & Mitigasi

| Risiko | Dampak | Mitigasi |
| --- | --- | --- |
| Format migrasi Google berubah | Impor gagal | Parser toleran terhadap field baru; pesan jelas; format diuji berkala |
| Google Authenticator menolak QR hasil ekspor kita | Fitur ekspor tidak berguna | Uji awal di M3 dengan round-trip nyata; backup `.otpbak` sebagai jalur utama |
| Keystore bermasalah di merek tertentu | Data tak terbaca | Arsitektur §9, tanpa StrongBox/auth-binding, uji multi-merek |
| Kehilangan kata sandi backup | Backup tak terbuka | Peringatan jelas; jalur cadangan: pindai ulang dari Google Authenticator |
| Perangkat tanpa Google Play Services | Pemindai ML Kit gagal | Cadangan ZXing |
| Screenshot/QR ekspor bocor | Secret terekspos | `FLAG_SECURE`, autentikasi ulang, peringatan |
| Waktu perangkat salah | Kode ditolak server | Banner waktu otomatis (F-09) |

## 18. Kriteria Penerimaan (Definition of Done)

1. Kode OTP identik dengan Google Authenticator untuk semua akun uji pada ≥ 20 siklus berturut-turut.
2. Impor 15+ akun lewat multi-QR berhasil; impor ulang hanya menambah akun baru, **0 duplikat**.
3. Setelah restore backup Android / pindah HP / ganti PIN & biometrik, aplikasi **tidak crash** dan menampilkan data atau layar pemulihan yang benar; tidak ada data terhapus otomatis.
4. Backup `.otpbak` dari HP A dapat dipulihkan di HP B (merek berbeda).
5. Ekspor QR dapat diimpor oleh Google Authenticator.
6. Hapus akun meminta konfirmasi dan permanen.
7. APK rilis ≤ 6 MB, tanpa izin INTERNET, `allowBackup=false`.
8. Semua unit & instrumented test di §14 lulus.

## 19. Pertanyaan Terbuka

- Apakah v1.1 perlu mendukung pindai `otpauth://` tunggal sebagai cadangan jika Google Authenticator tidak tersedia?
- Apakah perlu mengizinkan ganti nama akun (hanya tampilan) walau konsep aplikasi 'hanya menampilkan'?
- Apakah backup bersandi cukup via berkas manual, atau diinginkan pengingat otomatis berkala?

## Lampiran A – Dependensi (garis besar)

```
androidx.compose (BOM), material3, navigation-compose, lifecycle-viewmodel-compose
androidx.room: room-runtime, room-ktx, (ksp) room-compiler
androidx.camera: camera-core, camera-camera2, camera-lifecycle, camera-view
com.google.android.gms:play-services-mlkit-barcode-scanning (unbundled)
androidx.biometric:biometric
(opsional) com.google.zxing:core  → cadangan tanpa GMS
```

Tidak ada library protobuf, tidak ada Tink wajib, tidak ada Hilt/Retrofit/Glide.
