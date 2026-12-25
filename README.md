# Laci untuk Android

Teman dari [Laci di laptop](https://github.com/laci-app/laci-desktop): kirim dan ambil file antara HP dan laptop Windows lewat Wi-Fi yang sama. Terenkripsi, tanpa akun, tanpa cloud, tanpa iklan.

**[Unduh laci-hp.apk](https://github.com/laci-app/laci-mobile/releases/latest)**

*Android companion of Laci, a fast file manager for Windows. Sends files, text and scanned documents over the local network, encrypted. Plain Java, no libraries. The app is in Indonesian.*

## Yang bisa dilakukan

- **Bagikan ke Laci** dari aplikasi mana pun: foto, dokumen, video, teks.
- **Ambil** file dan teks yang disiapkan di laptop.
- **Foto dokumen**, luruskan, jadikan PDF di laptop.
- **File di laptop:** file yang terakhir dibuka di laptop langsung tampil. Atau cari, atau buka folder dan drive, lalu ambil. Hanya baca, dan mati sampai dinyalakan di laptop.

## Memakai

1. Pasang `laci-hp.apk`. Android akan meminta izin memasang dari luar Play Store.
2. Di laptop buka Laci, **Kirim lewat HP atau laptop**.
3. Di HP pilih laptopnya, lalu ketik kode 6 angka. Cukup sekali.

Tampilan terang atau gelap mengikuti HP. Bisa dipilih sendiri di titik tiga, **Tampilan**.

Perlu Android 8 atau lebih baru. Baru diuji di POCO X3 Pro (Android 12).

## Keamanan

- Semua data lewat TLS. Laptop punya sertifikat sendiri, dan kode 6 angka membuktikan sertifikat itu angka demi angka, jadi orang di tengah hanya bisa menebak.
- Aplikasi hanya mau menghubungi alamat jaringan lokal, tidak pernah ke internet.
- Menemukan celah? Jangan buat issue publik. Laporkan lewat [formulir privat](https://github.com/laci-app/laci-mobile/security/advisories/new).

## Membangun sendiri

Tanpa Gradle dan tanpa pustaka. Perlu JDK 17 dan Android SDK (platform 36, build-tools 36.0.0).

    powershell -ExecutionPolicy Bypass -File bangun.ps1      # tes sambungan, lalu laci-hp.apk

Tanpa kunci rilis, hasilnya ditandatangani dengan kunci debug. HP tidak menerimanya sebagai pembaruan dari versi rilis, jadi copot dulu yang lama.

HP dan laptop harus memakai versi sambungan yang sama. Kalau percakapan di antara keduanya berubah, naikkan `VERSION` di `Laptop.java` **dan** di `src/laptop.rs` milik laci-desktop.

## Lisensi

[GPL-3.0](LICENSE).
