package ro.voxify.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupTest {
    private val note = BackupNote("NOTE", 1, 2, 3, 2, 9, "„Citat”", "gândul meu", 1, 77)
    private val backup = Backup(Backup.APP, Backup.VERSION, 5, listOf(BackupBook("abc", "Titlu", position = Position(1, 2, 3), notes = listOf(note), days = listOf(BackupDay(20_000, 10, 20)))))

    @Test fun comesBackAsItWas() = assertEquals(backup, Backup.decode(backup.encode()))

    @Test fun otherFilesAreRefused() {
        listOf("", "nu e json", "{}", "[1]", backup.copy(app = "alta").encode(), backup.copy(version = 99).encode()).forEach { assertNull(it, Backup.decode(it)) }
    }
}
