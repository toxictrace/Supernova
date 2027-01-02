# MVP: no custom rules yet.

# kotlinx.serialization: keep generated serializers reachable through the
# reflective serializer() lookups the runtime performs.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.supernova.launcher.** {
    *** Companion;
}
-keepclasseswithmembers class com.supernova.launcher.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.supernova.launcher.**$$serializer { *; }

# Blood exports are resolved by their stable JNI symbol names.
-keep class com.supernova.launcher.gesture.BloodSwipeClassifier { *; }
-keep class com.supernova.launcher.data.BloodGridLimits { *; }

-keep class com.supernova.launcher.ui.BloodFolderReorderMath { *; }

-keep class com.supernova.launcher.ui.BloodNavigationMath { *; }
