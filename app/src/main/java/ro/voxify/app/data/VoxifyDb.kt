package ro.voxify.app.data

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [Book::class, Note::class, DayLog::class, Collection::class, CollectionBook::class, PageInk::class, Notebook::class, Sheet::class, Gone::class], version = 4,
    autoMigrations = [AutoMigration(1, 2), AutoMigration(2, 3), AutoMigration(3, 4)],
)
abstract class VoxifyDb : RoomDatabase() {
    abstract fun books(): BookDao
    abstract fun notes(): NoteDao
    abstract fun days(): DayDao
    abstract fun collections(): CollectionDao
    abstract fun ink(): InkDao
}
