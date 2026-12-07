# Reguły R8 dla buildu release.

# ShizukuShell.run() (data/ShellRunner.kt) wywołuje ukrytą metodę Shizuku.newProcess przez refleksję,
# więc R8 nie może jej usunąć ani zmienić jej nazwy.
-keep class rikka.shizuku.Shizuku { *; }

# WorkManager 2.10 używa Room 2.6.1, którego reguła konsumencka zachowuje klasę bazy, ale nie jej konstruktor.
# R8 w trybie full usuwa wtedy WorkDatabase_Impl.<init>() i aplikacja pada przy starcie (NoSuchMethodException).
-keep class * extends androidx.room.RoomDatabase { <init>(); }
