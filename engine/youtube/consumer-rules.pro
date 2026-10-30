# NewPipe Extractor (Plan A). Viajan con el módulo: si se quita :engine:youtube, se van con él.

# Rhino interpreta el reproductor de YouTube y usa reflexión sobre sus propias clases.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
# APIs de escritorio de Java que Rhino referencia pero Android no trae (no se usan en la app).
-dontwarn java.beans.**
-dontwarn javax.script.**
# El optimizador de Rhino (invokedynamic) no corre en Android: NewPipe usa el modo intérprete.
-dontwarn jdk.dynalink.**

# Patrones de fechas relativas que NewPipe carga por nombre.
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
# Listas largas: las páginas siguientes de una lista se piden con mensajes protobuf-lite, que leen sus campos por
# reflexión. Sin esto, la versión final (R8) no puede leer listas de más de una página ("No se pudo leer la lista").
-keep class org.schabi.newpipe.extractor.services.youtube.protos.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
