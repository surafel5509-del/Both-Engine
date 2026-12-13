# Room schema is always required; keep generated implementations and entities.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# Compose runtime reflection (snapshot state in saved instance state).
-dontwarn androidx.compose.**

# The renderer and audio engine are touched from native/GL callbacks.
-keep class com.ugse.studio.engine.** { *; }
-keep class com.ugse.studio.runtime.** { *; }

# PlayerActivity and MainActivity are referenced from the manifest only.
-keep class com.ugse.studio.MainActivity { *; }
-keep class com.ugse.studio.PlayerActivity { *; }
-keep class com.ugse.studio.UgseApplication { *; }

# AndroidX startup / work metadata.
-keep class androidx.startup.** { *; }

# Keep annotations used by the JSON codec and by Compose previews.
-keepattributes *Annotation*, InnerClasses, Signature, SourceFile, LineNumberTable

# kotlinx-coroutines internals warn about optional dependencies.
-dontwarn kotlinx.coroutines.**
-dontwarn org.jetbrains.annotations.**

# Suppress warnings from optional SoundPool/MediaPlayer paths.
-dontwarn android.media.**
