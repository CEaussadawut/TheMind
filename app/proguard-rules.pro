# Keep kotlinx.serialization & Ktor classes intact
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.themind.game.core.model.**$$serializer { *; }
-keepclassmembers class com.themind.game.core.model.** { *** Companion; }
-keepclasseswithmembers class com.themind.game.core.model.** { kotlinx.serialization.KSerializer serializer(...); }
