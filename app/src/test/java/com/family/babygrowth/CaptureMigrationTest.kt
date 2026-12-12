package com.family.babygrowth

import androidx.sqlite.db.SupportSQLiteDatabase
import com.family.babygrowth.data.db.MIGRATION_9_10
import com.family.babygrowth.data.db.MIGRATION_10_11
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

class CaptureMigrationTest {
    @Test
    fun migrationKeepsV9AttachmentsAndDefaultsToUnknown() {
        val schema = File("schemas/com.family.babygrowth.data.db.AppDatabase/9.json")
        val entities = Json.parseToJsonElement(schema.readText()).jsonObject
            .getValue("database").jsonObject.getValue("entities").jsonArray
        val sql = mutableListOf("PRAGMA foreign_keys=ON")
        for (entity in entities) {
            val table = entity.jsonObject.getValue("tableName").jsonPrimitive.content
            sql += entity.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table)
        }
        sql += "INSERT INTO child VALUES (1,'test','F',0,NULL,'child',1)"
        sql += "INSERT INTO diary VALUES (3,1,10,10,0,'','',NULL,'d',1,NULL,'',0)"
        sql += "INSERT INTO photo VALUES (1,'DIARY',3,'a',2),(2,'MEDICAL',4,'b',1)"
        sql += "INSERT INTO diary_video VALUES (5,1,'d','v','c','p',10,20,'hash','video/mp4',3,1)"
        val db = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader, arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            check(method.name == "execSQL")
            sql += args!![0].toString()
            null
        } as SupportSQLiteDatabase
        MIGRATION_9_10.migrate(db)
        MIGRATION_10_11.migrate(db)
        sql += "SELECT id,name,syncId,avatarUpdatedAt IS NULL FROM child"
        sql += "SELECT id,ownerType,path,sort,capturedAt IS NULL,captureSource FROM photo ORDER BY id"
        sql += "SELECT id,syncId,videoPath,sort,capturedAt IS NULL,captureSource FROM diary_video"
        val process = ProcessBuilder("sqlite3", "-bail", ":memory:").redirectErrorStream(true).start()
        process.outputStream.bufferedWriter().use { it.write(sql.joinToString(";\n", postfix = ";\n")) }
        val rows = process.inputStream.bufferedReader().readLines()
        assertEquals(rows.joinToString(), 0, process.waitFor())
        assertEquals(listOf("1|test|child|1", "1|DIARY|a|2|1|0", "2|MEDICAL|b|1|1|0", "5|v|c|3|1|0"), rows)
    }
}
