# Laci untuk Android

Pasangan [Laci di laptop](https://github.com/laci-app/laci-desktop): kirim dan ambil file antara HP dan laptop Windows lewat Wi-Fi yang sama. Terenkripsi, tanpa akun, tanpa cloud, tanpa iklan.

**[Download laci-hp.apk](https://github.com/laci-app/laci-mobile/releases/latest)**

*Android companion of Laci, a fast file manager for Windows. Sends files, text and scanned documents over the local network, encrypted. Plain Java, no libraries. The app is in Indonesian.*

## Yang bisa dilakukan

- **Bagikan ke Laci** dari aplikasi mana pun: foto, dokumen, video, teks, link.
- **Ambil** file dan teks yang disiapkan di laptop.
- **Scan dokumen** pakai kamera, hasilnya jadi PDF di laptop.
- **File di laptop:** file yang terakhir dibuka di laptop langsung tampil. Atau cari, atau buka folder dan drive, lalu ambil. HP hanya bisa membaca, dan fitur ini mati sampai dinyalakan di laptop.

## Memakai

1. Install `laci-hp.apk`. Android akan minta izin install dari luar Play Store.
2. Di laptop buka Laci, **Kirim lewat HP atau laptop**.
3. Di HP pilih laptopnya, lalu ketik kode 6 angka. Cukup sekali.

Tampilan terang atau gelap mengikuti HP. Bisa dipilih sendiri di titik tiga, **Tampilan**.

Perlu Android 8 atau lebih baru. Baru diuji di POCO X3 Pro (Android 12).

## Keamanan

- Semua data lewat TLS. Laptop punya sertifikat sendiri yang dicek lewat kode 6 angka, satu angka per langkah. Penyusup di jaringan (man-in-the-middle) cuma bisa menebak kodenya.
- Aplikasi hanya mau menghubungi alamat jaringan lokal, tidak pernah ke internet.
- Menemukan celah keamanan? Jangan buat issue publik. Laporkan lewat [form privat](https://github.com/laci-app/laci-mobile/security/advisories/new).

## Build sendiri

Tanpa Gradle dan tanpa library. Perlu JDK 17 dan Android SDK (platform 36, build-tools 36.0.0).

    powershell -ExecutionPolicy Bypass -File bangun.ps1      # tes protokol, lalu laci-hp.apk

Tanpa release key, APK-nya di-sign pakai debug key. HP tidak menerimanya sebagai update dari versi rilis, jadi uninstall dulu yang lama.

HP dan laptop harus memakai versi protokol yang sama. Kalau protokolnya berubah, naikkan `VERSION` di `Laptop.java` **dan** di `src/laptop.rs` milik laci-desktop.

## Lisensi

[GPL-3.0](LICENSE).
