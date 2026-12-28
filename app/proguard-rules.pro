# Preserve Kotlinx Serialization descriptors
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.wristtunes.data.api.dto.**$$serializer { *; }
-keepclassmembers class io.github.wristtunes.data.api.dto.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.wristtunes.data.api.dto.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.wristtunes.data.model.SavedServer*$$serializer { *; }
-keepclassmembers class io.github.wristtunes.data.model.SavedServer* {
    *** Companion;
}
-keepclasseswithmembers class io.github.wristtunes.data.model.SavedServer* {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.wristtunes.data.update.**$$serializer { *; }
-keepclassmembers class io.github.wristtunes.data.update.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.wristtunes.data.update.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve Room database, entities, and migrations
-keep class * extends androidx.room.RoomDatabase
-keep class * extends androidx.room.migration.Migration
-keep class io.github.wristtunes.data.offline.WristTunesDatabase { *; }
-keep class io.github.wristtunes.data.offline.**Entity { *; }

# Preserve Wear OS system-bound surfaces and Coil bitmap transformation
-keep class io.github.wristtunes.tile.WristTunesTileService { *; }
-keep class io.github.wristtunes.complication.NowPlayingComplicationService { *; }
-keep class io.github.wristtunes.ui.screens.AmbientGlowTransformation { *; }
