# OneClick Location Finder — release rules (minify is currently disabled).
# Room keeps generated implementations whose names Compose/Room reflect on;
# add keeps here before enabling shrinking.
-keep class androidx.room.RoomDatabase { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# WorkManager (v3.3.7 audit M-6): the runtime instantiates worker classes
# reflectively via their (Context, WorkerParameters) constructor. Keep that
# constructor so a future minification cannot silently break the background
# update-check worker (and its notifications). isMinifyEnabled stays false
# for now; this rule future-proofs the day it does not.
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
