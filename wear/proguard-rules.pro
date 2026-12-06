# kotlinx.serialization: keep generated serializers for the saved course and round files.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class caddie.core.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class caddie.core.**$$serializer { *; }
