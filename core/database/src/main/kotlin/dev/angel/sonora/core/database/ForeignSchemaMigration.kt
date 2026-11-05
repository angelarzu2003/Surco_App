package dev.angel.sonora.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Migraciones escritas a mano; las demás las genera Room (ver [SonoraDatabase]). */
fun sonoraMigrations(context: Context): Array<Migration> = arrayOf(
    // La 12 es la 10 sin cambios: el número 11 ya lo usó la 1.9.1 de otra rama, con otro esquema.
    object : Migration(LAST_SHARED_VERSION, SKIPPED_VERSION + 1) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    },
    ForeignSchemaMigration(context, from = SKIPPED_VERSION),
)

/** Última versión de la base que comparten esta línea y la otra rama. */
private const val LAST_SHARED_VERSION = 10

/** La que usó la otra rama (1.9.1) con un esquema propio; esta línea la salta. */
private const val SKIPPED_VERSION = 11

/**
 * Base que dejó una versión de otra rama de la app (la 1.9.1 de otra PC usó la versión 11 con un esquema que esta
 * línea no conoce): en vez de cerrarse al abrir, se acomoda al esquema actual sin perder lo que tengan en común.
 *
 * El esquema de destino sale de una base en memoria creada por Room con el código actual, así que siempre es el de
 * [SonoraDatabase.VERSION]. Cada tabla se reconstruye con su forma actual copiando las columnas que existan en las
 * dos; las que falten toman su valor por omisión. Las tablas que solo existían en la otra rama se dejan como están
 * (Room no las revisa) para que sus datos sigan ahí si esa función llega a esta línea. Durante una migración las
 * llaves foráneas están apagadas (Room las enciende al abrir), así que reconstruir una tabla no borra en cascada.
 */
internal class ForeignSchemaMigration(private val context: Context, from: Int) : Migration(from, SonoraDatabase.VERSION) {

    override fun migrate(db: SupportSQLiteDatabase) {
        val existing = db.names("table")
        val tables = referenceSchema()
        for (table in tables.filterNot { it.virtual }) {
            if (table.name !in existing) {
                db.execSQL(table.sql)
                table.indices.forEach { (_, sql) -> db.execSQL(sql) }
                continue
            }
            rebuild(db, table)
        }
        // El índice de búsqueda se vuelve a crear y a llenar desde las canciones.
        for (table in tables.filter { it.virtual }) {
            db.execSQL("DROP TABLE IF EXISTS `${table.name}`")
            db.execSQL(table.sql)
            if ("content=" in table.sql) db.execSQL("INSERT INTO `${table.name}`(`${table.name}`) VALUES('rebuild')")
        }
    }

    private fun rebuild(db: SupportSQLiteDatabase, table: Table) {
        val temp = "_new_${table.name}"
        val old = db.columnNames(table.name)
        // Los índices viejos se quitan antes: los nuevos usan los mismos nombres y van en la tabla nueva.
        db.indicesOf(table.name).forEach { db.execSQL("DROP INDEX IF EXISTS `$it`") }
        db.execSQL(table.sql.replaceFirst("`${table.name}`", "`$temp`"))
        table.indices.forEach { (_, sql) -> db.execSQL(sql.replaceFirst("ON `${table.name}`", "ON `$temp`")) }
        val names = table.columns.joinToString { "`${it.name}`" }
        val values = table.columns.joinToString { it.valueFrom(old) }
        // OR IGNORE: una fila que choque con una regla nueva (p. ej. repetida) se omite en vez de cerrar la app.
        db.execSQL("INSERT OR IGNORE INTO `$temp` ($names) SELECT $values FROM `${table.name}`")
        db.execSQL("DROP TABLE `${table.name}`")
        db.execSQL("ALTER TABLE `$temp` RENAME TO `${table.name}`")
    }

    /** Tablas, columnas e índices tal como Room los crea hoy. */
    private fun referenceSchema(): List<Table> {
        val reference = Room.inMemoryDatabaseBuilder(context, SonoraDatabase::class.java).build()
        try {
            val db = reference.openHelper.writableDatabase
            val objects = db.query("SELECT type, name, tbl_name, sql FROM sqlite_master WHERE sql IS NOT NULL").use { c ->
                buildList { while (c.moveToNext()) add(SchemaObject(c.getString(0), c.getString(1), c.getString(2), c.getString(3))) }
            }
            val virtual = objects.filter { it.type == "table" && it.sql.startsWith("CREATE VIRTUAL TABLE") }.map { it.name }
            return objects
                .filter { it.type == "table" && !it.internal() && virtual.none { v -> it.name.startsWith("${v}_") } }
                .map { table ->
                    Table(
                        name = table.name,
                        sql = table.sql,
                        columns = if (table.name in virtual) emptyList() else db.columns(table.name),
                        indices = objects.filter { it.type == "index" && it.table == table.name }.map { it.name to it.sql },
                        virtual = table.name in virtual,
                    )
                }
        } finally {
            reference.close()
        }
    }

    private class SchemaObject(val type: String, val name: String, val table: String, val sql: String) {
        fun internal() = name.startsWith("sqlite_") || name == "room_master_table" || name == "android_metadata"
    }

    private class Table(
        val name: String,
        val sql: String,
        val columns: List<Column>,
        val indices: List<Pair<String, String>>,
        val virtual: Boolean,
    )

    private class Column(val name: String, val type: String, val notNull: Boolean, val default: String?) {
        /** Lo que se copia: la columna vieja si existe; si no (o viene vacía y no puede), su valor por omisión. */
        fun valueFrom(old: Set<String>): String {
            val fallback = default ?: zero()
            return when {
                name.lowercase() in old -> if (notNull) "COALESCE(`$name`, $fallback)" else "`$name`"
                notNull || default != null -> fallback
                else -> "NULL"
            }
        }

        private fun zero(): String {
            val affinity = type.uppercase()
            return when {
                "INT" in affinity -> "0"
                "REAL" in affinity || "FLOA" in affinity || "DOUB" in affinity -> "0.0"
                "BLOB" in affinity -> "X''"
                else -> "''"
            }
        }
    }

    private fun SupportSQLiteDatabase.names(type: String): Set<String> =
        query("SELECT name FROM sqlite_master WHERE type = ?", arrayOf(type)).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }

    private fun SupportSQLiteDatabase.indicesOf(table: String): List<String> =
        query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = ? AND sql IS NOT NULL", arrayOf(table)).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }

    private fun SupportSQLiteDatabase.columnNames(table: String): Set<String> = columns(table).mapTo(HashSet()) { it.name.lowercase() }

    private fun SupportSQLiteDatabase.columns(table: String): List<Column> = query("PRAGMA table_info(`$table`)").use { c ->
        val name = c.getColumnIndexOrThrow("name")
        val type = c.getColumnIndexOrThrow("type")
        val notNull = c.getColumnIndexOrThrow("notnull")
        val default = c.getColumnIndexOrThrow("dflt_value")
        buildList {
            while (c.moveToNext()) {
                add(Column(c.getString(name), c.getString(type), c.getInt(notNull) != 0, c.getString(default)))
            }
        }
    }
}
