-keep class com.google.crypto.tink.** { *; }
-keep class com.google.mlkit.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * extends androidx.room.RoomDatabase {
    public abstract *** dao();
}
-keep class com.vaultx.app.data.VaultDocument { *; }
-keep class com.vaultx.app.data.VaultDocumentFile { *; }
-keep class androidx.biometric.** { *; }
-keep class androidx.credentials.** { *; }
-keep class com.google.android.gms.auth.** { *; }
-dontwarn com.google.crypto.tink.**
-dontwarn com.google.mlkit.**
-dontwarn androidx.credentials.**
-dontwarn com.google.android.gms.auth.**
