-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.coda.android.core.sandbox.** { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.coda.android.core.model.** { *; }
