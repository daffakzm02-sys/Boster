# Aturan ProGuard/R8. Saat ini minify dimatikan (isMinifyEnabled = false),
# jadi file ini tidak berpengaruh. Isi di bawah dipakai jika minify diaktifkan nanti.

# Shizuku dipanggil lewat reflection
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
