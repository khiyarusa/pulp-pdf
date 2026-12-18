package dev.pumpkinlabs.pulp.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        DocumentEntity::class,
        CollectionEntity::class,
        AnnotationEntity::class,
        BookmarkEntity::class,
        NoteEntity::class,
        FlashcardEntity::class,
        StudySessionEntity::class,
        TextSnippetEntity::class,
        OcrPageEntity::class,
        BackupHistoryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class PulpDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun collectionDao(): CollectionDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun studyDao(): StudyDao
    abstract fun maintenanceDao(): MaintenanceDao

    companion object {
        const val SCHEMA_VERSION = 1
        const val DATABASE_NAME = "pulp.db"

        fun create(context: Context): PulpDatabase =
            Room.databaseBuilder(context.applicationContext, PulpDatabase::class.java, DATABASE_NAME)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
