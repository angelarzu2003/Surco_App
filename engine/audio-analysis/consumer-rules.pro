# JNA y los enlaces de UniFFI se resuelven por reflexión (nombres de métodos nativos y campos de Structure).
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-keep class dev.angel.sonora.engine.rust.** { *; }
-dontwarn java.awt.**
