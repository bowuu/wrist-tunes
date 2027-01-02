# Preserve Kotlinx Serialization descriptors for GitHub Releases OTA updater (`github` flavor only).
-keep,includedescriptorclasses class io.github.wristtunes.data.update.**$$serializer { *; }
-keepclassmembers class io.github.wristtunes.data.update.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.wristtunes.data.update.** {
    kotlinx.serialization.KSerializer serializer(...);
}
