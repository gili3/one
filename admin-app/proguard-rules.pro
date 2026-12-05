# R8 / ProGuard rules (release builds are minified and resource-shrunk).
# Firebase, Hilt, Coil, Maps and Credentials ship their own consumer rules, so this file only adds what the app needs.
# Data is mapped by hand from Firestore snapshots (no reflection-based POJOs), so no model classes need keeping.

# Readable crash traces in Crashlytics (the mapping file is uploaded by the Crashlytics Gradle plugin).
-keepattributes SourceFile,LineNumberTable,Signature,*Annotation*
-renamesourcefileattribute SourceFile

# Optional TLS providers referenced by OkHttp (Coil network) that are not on Android.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
