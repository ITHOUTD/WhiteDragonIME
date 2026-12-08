package com.whale.ime.notes

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(tableName = "notes")
data class Note(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val body: String = "",
    val category: String = "",
    val tags: String = "",
    val markdown: Boolean = true,
    val pinned: Boolean = false,
    val modified: Long = System.currentTimeMillis(),
) {
    val label: String get() = title.ifBlank { body.lineSequence().firstOrNull { it.isNotBlank() }?.take(60).orEmpty() }
        .ifBlank { "未命名笔记" }

    fun contains(query: String): Boolean =
        sequenceOf(title, body, category, tags).any { it.contains(query, ignoreCase = true) }

    fun tagList(): List<String> = tags.split(',', '，', '、').map(String::trim).filter(String::isNotEmpty).distinct()
}

@Dao
interface NotesDao {
    @Query("SELECT * FROM notes ORDER BY pinned DESC, modified DESC, id ASC")
    fun observe(): Flow<List<Note>>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun find(id: String): Note?

    @Query("""
        SELECT * FROM notes WHERE instr(lower(title), lower(:query)) > 0
        OR instr(lower(body), lower(:query)) > 0 OR instr(lower(category), lower(:query)) > 0
        OR instr(lower(tags), lower(:query)) > 0
        ORDER BY CASE WHEN :query = '' THEN 0 ELSE pinned END DESC, modified DESC, id ASC LIMIT :limit
    """)
    suspend fun search(query: String, limit: Int): List<Note>

    @Upsert
    suspend fun save(note: Note)

    @Query("UPDATE notes SET category = coalesce(:category, category), tags = coalesce(:tags, tags), pinned = coalesce(:pinned, pinned), modified = :modified WHERE id = :id")
    suspend fun organize(id: String, category: String?, tags: String?, pinned: Boolean?, modified: Long): Int

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: String)
}

// Notes have their own lifecycle and never trigger a migration of the owner's IME database.
@Database(entities = [Note::class], version = 1, exportSchema = false)
abstract class NotesStore : RoomDatabase() {
    abstract fun notes(): NotesDao

    companion object {
        @Volatile private var instance: NotesStore? = null

        fun dao(context: Context): NotesDao = (instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, NotesStore::class.java, "ime_notes",
            ).build().also { instance = it }
        }).notes()
    }
}
