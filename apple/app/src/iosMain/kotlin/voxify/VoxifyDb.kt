package ro.voxify.app.data

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor

/** The same tables as in the Android version. There is nothing older to carry over here. */
@Database(
    entities = [Book::class, Note::class, DayLog::class, Collection::class, CollectionBook::class, PageInk::class, Notebook::class, Sheet::class, Gone::class],
    version = 4, exportSchema = false,
)
@ConstructedBy(VoxifyDbMaker::class)
abstract class VoxifyDb : RoomDatabase() {
    abstract fun books(): BookDao
    abstract fun notes(): NoteDao
    abstract fun days(): DayDao
    abstract fun collections(): CollectionDao
    abstract fun ink(): InkDao
}

@Suppress("NO_ACTUAL_FOR_EXPECT", "EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect object VoxifyDbMaker : RoomDatabaseConstructor<VoxifyDb> { override fun initialize(): VoxifyDb }
