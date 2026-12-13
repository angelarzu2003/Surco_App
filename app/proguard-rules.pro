# Hilt, Room, Media3, Coil y Compose traen sus propias reglas (consumer rules).

# Sin logs en la versión de producción (plan: "Registros (logs)" en Seguridad).
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}


# --- Más difícil de leer al descompilar (ADR 0041) ---
# Todas las clases renombradas van a un solo paquete sin nombre (no se ve la estructura de módulos y carpetas) y R8 puede
# cambiar la visibilidad para inlinear y mezclar más. Lo que se busca por nombre ya está en las reglas de cada módulo.
-repackageclasses ''
-allowaccessmodification
# Los archivos se llaman todos "SourceFile"; los números de línea se quedan para leer los cierres con mapping.txt
# (se guarda junto a cada versión publicada en app/release).
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable
# Kotlin deja el nombre de cada parámetro en sus comprobaciones de null ("checkNotNullParameter(x, "titulo")"), lo que
# en un APK ofuscado regala los nombres originales. Fuera en la versión final; un null que llegara igual falla después.
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
    public static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
    public static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    public static void checkExpressionValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkReturnedValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkReturnedValueIsNotNull(java.lang.Object, java.lang.String, java.lang.String);
    public static void checkFieldIsNotNull(java.lang.Object, java.lang.String);
    public static void checkFieldIsNotNull(java.lang.Object, java.lang.String, java.lang.String);
}
