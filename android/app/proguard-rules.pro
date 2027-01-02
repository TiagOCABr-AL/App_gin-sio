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

# Chamado a partir do Rust pelo nome (rust/android/src/lib.rs)
-keep class pt.bigorna.core.nativo.Nativo { native <methods>; }
