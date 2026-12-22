# kotlinx.serialization: manter serializers gerados dos modelos
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class pt.bigorna.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class pt.bigorna.** {
    kotlinx.serialization.KSerializer serializer(...);
}
