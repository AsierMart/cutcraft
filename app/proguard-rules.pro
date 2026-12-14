# ProGuard / R8 rules for ShapeDivider

# Keep ONNX Runtime JNI classes and callbacks
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Keep Google Play Billing & AdMob internal interfaces
-keep class com.android.billingclient.** { *; }
-dontwarn com.android.billingclient.**
-keep class com.google.android.gms.ads.** { *; }
-dontwarn com.google.android.gms.ads.**

# Keep CameraX reflection-instantiated classes
-keep class androidx.camera.** { *; }
