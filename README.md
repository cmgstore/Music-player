# Music Player Frizz

Music player Android ringan berbahasa Indonesia: putar file musik lokal
multi-format dan radio streaming online dalam satu player, dengan playlist
yang tersimpan permanen.

![Screenshot](docs/screenshot.png)

> Screenshot belum tersedia — tambahkan tangkapan layar aplikasi di
> `docs/screenshot.png` lalu baris di atas akan menampilkannya.

## Fitur

- **Multi-format file lokal**: FLAC, MP3, MP4/M4A, OGG, WAV, AAC, OPUS,
  3GP, AMR, MIDI (sesuai dukungan MediaPlayer Android). Label format lagu
  yang sedang diputar tampil di layar dan di playlist.
- **Video MP4**: file MP4 yang punya trek video ditampilkan videonya di
  area video dalam aplikasi; audionya tetap jalan di background.
- **Online/streaming**: preset radio internet publik SomaFM
  (Groove Salad, Drone Zone, Lush) + kolom input URL stream sendiri.
- **Playlist permanen**: daftar lagu (file lokal maupun stasiun stream)
  dan lagu terakhir yang diputar tersimpan di perangkat, jadi setelah
  aplikasi ditutup paksa atau HP restart playlist kembali lagi tanpa
  pilih ulang. Tidak ada auto-play saat aplikasi dibuka. Ada tombol
  **Hapus Playlist** untuk bersih-bersih.
- Kontrol lengkap: play/pause, next/prev, seekbar, shuffle, repeat
  (mati/semua/satu lagu), judul dari metadata (judul — artis).
- Jalan di background lewat foreground service + notifikasi dengan
  tombol kontrol.
- UI gelap, tombol besar, bahasa Indonesia. Ukuran APK ~30 KB.
- Android 8.0 (API 26) ke atas.

## Format yang didukung

| Format | Ekstensi | Catatan |
| --- | --- | --- |
| FLAC | `.flac` | Lossless |
| MP3 | `.mp3` | |
| MP4 / M4A | `.mp4`, `.m4a`, `.m4v` | Trek video MP4 ditampilkan |
| OGG | `.ogg`, `.oga` | |
| WAV | `.wav` | |
| AAC | `.aac` | |
| OPUS | `.opus` | Tergantung perangkat |
| 3GP / AMR / MIDI | `.3gp`, `.amr`, `.mid` | |
| Streaming | URL `http(s)://` | Radio internet / stream audio |

Pemilih file mendaftarkan MIME type tiap format secara eksplisit supaya
file `.flac` dan `.mp4` tidak tersembunyi di file manager, dan hasil
pilihan difilter lagi berdasarkan ekstensi/MIME di kode.

## Install APK

1. Buka tab **Releases** di repo ini.
2. Unduh `MusicPlayer-Frizz.apk` dari rilis terbaru.
3. Install di HP Android (izinkan "install aplikasi tidak dikenal"
   bila diminta).
4. Buka aplikasi, tap **Pilih Lagu dari HP**, pilih file musikmu
   (boleh banyak sekaligus), atau putar radio streaming.

## Build dari source

Tanpa Gradle — build manual memakai `aapt2`, `javac`, `d8`, `zipalign`,
dan `apksigner`:

```bash
# Butuh JDK 17 dan Android SDK (platform android-34, build-tools 34.0.0)
export JAVA_HOME=/path/ke/jdk17
export ANDROID_HOME=/path/ke/android-sdk
./build.sh
# Hasil: build/MusicPlayer-Frizz.apk
```

Variabel opsional: `APK_OUT` (path APK hasil) dan `KEYSTORE_PATH`
(lokasi debug keystore; digenerate otomatis bila belum ada).

## GitHub Actions

- **Build APK** (`.github/workflows/build-apk.yml`): setiap push/PR,
  APK dibangun di runner Ubuntu dan diunggah sebagai artifact.
- **Release** (`.github/workflows/release.yml`): push tag `v*`
  (mis. `git tag v2.0 && git push origin v2.0`) akan membangun APK dan
  mengunggahnya ke GitHub Releases.

APK hasil CI ditandatangani debug key yang digenerate runner, jadi
tanda tangannya berbeda dari build lokal — untuk install menimpa versi
lokal, uninstall dulu versi lama (playlist tersimpan ikut terhapus).

## Batasan

- Belum ada equalizer, lirik, dan cover album.
- Stream format yang tidak didukung MediaPlayer (sebagian HLS/DRM)
  bisa gagal diputar; pesan error ditampilkan di UI.
- APK debug-signed: cukup untuk install manual, bukan rilis Play Store.

## Lisensi

[MIT](LICENSE)
