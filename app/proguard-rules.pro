-dontwarn org.osmdroid.**
-keep class org.osmdroid.** { *; }

-dontwarn org.locationtech.jts.**
-dontwarn java.awt.**

-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.walksim.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.walksim.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
