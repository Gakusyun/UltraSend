# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.chikika.ultrasend.**$$serializer { *; }
-keepclassmembers class com.chikika.ultrasend.** {
    *** Companion;
}
-keepclasseswithmembers class com.chikika.ultrasend.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# BouncyCastle: only the certificate builder is used directly. No provider is
# registered, so the rest can be shrunk.
-dontwarn org.bouncycastle.**
-keep class org.bouncycastle.cert.jcajce.** { *; }
-keep class org.bouncycastle.operator.jcajce.** { *; }
-keep class org.bouncycastle.asn1.x500.** { *; }
-keep class org.bouncycastle.asn1.x509.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
