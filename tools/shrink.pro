# Isolate bundled dependencies from KS's own Bouncy Castle version.
-repackageclasses io.github.baileyboy0304.ksextras.vendor
-printmapping vendor-mapping.txt
-keepattributes *Annotation*,InnerClasses,EnclosingMethod
-keep class io.github.baileyboy0304.ksextras.** { *; }
-keep,allowobfuscation class org.bouncycastle.jcajce.provider.digest.MD4$Digest { public <init>(); }
# These optional desktop/servlet/Kerberos adapters are unused on Android.
-dontwarn javax.servlet.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.kerberos.**
-dontwarn javax.annotation.**
-dontwarn java.lang.management.**
