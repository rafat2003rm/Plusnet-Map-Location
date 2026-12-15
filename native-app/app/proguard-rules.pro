# OneClick Location Finder — release rules (minify is currently disabled).
# Room keeps generated implementations whose names Compose/Room reflect on;
# add keeps here before enabling shrinking.
-keep class androidx.room.RoomDatabase { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
