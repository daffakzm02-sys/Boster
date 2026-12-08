# Game Booster

Booster performa untuk banyak game (pilih dan tambah game sendiri). Setelan renderer Vulkan khusus Genshin.

Aplikasi booster performa berbasis Shizuku. Build lewat Codemagic (`codemagic.yaml`).

## Build di Codemagic
1. Ekstrak zip, lalu upload ISI folder GenshinBooster ke GitHub/GitLab/Bitbucket sehingga `codemagic.yaml` berada di root repo.
2. Tambahkan repo di Codemagic, pilih workflow `android-debug`.
3. Hasil: APK debug di bagian Artifacts.

## Cara pakai di HP
1. Install & jalankan Shizuku (aktifkan lewat Wireless debugging).
2. Buka aplikasi ini, tekan "1. Hubungkan Shizuku", beri izin.
3. Atur grafik dan whitelist, lalu tekan "Boost & Buka Genshin".
4. Auto-Boost: nyalakan layanan di Pengaturan Aksesibilitas.
5. Monitor suhu: beri izin "tampil di atas aplikasi lain".

## Catatan
- Shizuku mode ADB tidak sama dengan root: tidak bisa overclock atau mengubah prioritas CPU.
- Edit file grafik Genshin hanya berhasil jika file graphicsSetting.ini memang ada.
  Jika tidak ditemukan, aplikasi memberi tahu dan grafik diatur manual di dalam game.
- Tombol "Reset ke Normal" mengembalikan refresh rate, animasi, DNS, dan file grafik (.bak).
