package com.omgodse.notally.room

import android.app.Application
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Crea una base real de la versión 9 (1.4.30) y la abre con la app nueva. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration10Test {

    @Test fun notesSurviveAndRoomAcceptsTheNewSchema() {
        val context = RuntimeEnvironment.getApplication()
        val schema = JSONObject(File(
            "schemas/com.omgodse.notally.room.NotallyDatabase/9.json").readText())
            .getJSONObject("database")
        val callback = object : SupportSQLiteOpenHelper.Callback(9) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                val entities = schema.getJSONArray("entities")
                for (i in 0 until entities.length()) entities.getJSONObject(i).let { entity ->
                    val table = entity.getString("tableName")
                    db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                    val indices = entity.optJSONArray("indices") ?: return@let
                    for (j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j)
                        .getString("createSql").replace("\${TABLE_NAME}", table))
                }
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, from: Int, to: Int) = Unit
        }
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name("old.db")
                .callback(callback).build()).use {
            it.writableDatabase.execSQL("INSERT INTO BaseNote (type,folder,color,title,pinned," +
                "timestamp,labels,body,spans,items,images,audios,uuid) VALUES ('NOTE','NOTES'," +
                "'DEFAULT','Título',1,12345,'[]','Cuerpo','[]','[]','[]','[]','abc')")
        }

        val room = Room.databaseBuilder(context, NotallyDatabase::class.java, "old.db")
            .addMigrations(NotallyDatabase.Companion.Migration10)
            .allowMainThreadQueries().build()
        room.openHelper.writableDatabase.query(
            "SELECT title, body, pinned, timestamp, uuid, modifiedAt FROM BaseNote").use { c ->
            assertEquals(1, c.count)
            c.moveToFirst()
            assertEquals("Título", c.getString(0))
            assertEquals("Cuerpo", c.getString(1))
            assertEquals(1, c.getInt(2))
            assertEquals(12345L, c.getLong(3))
            assertEquals("abc", c.getString(4))
            assertEquals(12345L, c.getLong(5))
        }
        room.close()
    }
}
