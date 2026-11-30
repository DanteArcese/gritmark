# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class ** { *** Companion; }

# ML Kit barcode scanning. ML Kit builds its components by reflection (registrars listed in the
# manifest), so R8 full mode can't see where some fields are written and removes them — the
# release build then crashed with an NPE inside com.google.mlkit.vision.barcode.internal as soon
# as the scanner was created (GitHub issue #1). Keep ML Kit's classes as they ship.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode_bundled.** { *; }
-keep class com.google.firebase.components.** { *; }
