# Hilt, Room, Media3, Coil y Compose traen sus propias reglas (consumer rules).

# Sin logs en la versión de producción (plan: "Registros (logs)" en Seguridad).
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}

