package com.lagradost.cloudstream3.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRotationTest {
    private fun autoName(date: String) = BackupRotation.backupFileName(true, date)

    @Test
    fun `automatic backup names are recognized but manual and malformed names are not`() {
        assertTrue(BackupRotation.isAutomaticBackupName("CS3_AutoBackup_2026_12_17_12_30.txt"))
        assertFalse(BackupRotation.isAutomaticBackupName("CS3_Backup_2026_12_17_12_30.txt"))
        assertFalse(BackupRotation.isAutomaticBackupName("CS3_AutoBackup_2026_12_17_12_30.json"))
        assertFalse(BackupRotation.isAutomaticBackupName("prefix_CS3_AutoBackup_2026_12_17_12_30.txt"))
        assertFalse(BackupRotation.isAutomaticBackupName("CS3_AutoBackup_not_a_date.txt"))
    }

    @Test
    fun `no backups are deleted while fewer than four automatic backups exist`() {
        val existing = listOf(
            autoName("2026_12_17_10_00"),
            autoName("2026_12_17_11_00"),
            autoName("2026_12_17_12_00"),
        )
        val toDelete = BackupRotation.automaticBackupNamesToDelete(
            existing,
            autoName("2026_12_17_13_00")
        )
        assertTrue(toDelete.isEmpty())
    }

    @Test
    fun `oldest automatic backup is deleted when adding a fifth`() {
        val oldest = autoName("2026_12_17_09_00")
        val existing = listOf(
            autoName("2026_12_17_12_00"),
            oldest,
            autoName("2026_12_17_11_00"),
            autoName("2026_12_17_10_00"),
        )
        val toDelete = BackupRotation.automaticBackupNamesToDelete(
            existing,
            autoName("2026_12_17_13_00")
        )
        assertEquals(listOf(oldest), toDelete)
    }

    @Test
    fun `manual backups are never deleted or counted toward the limit`() {
        val manual = "CS3_Backup_2020_01_01_00_00.txt"
        val existing = listOf(
            manual,
            autoName("2026_12_17_09_00"),
            autoName("2026_12_17_10_00"),
            autoName("2026_12_17_11_00"),
            autoName("2026_12_17_12_00"),
        )
        val toDelete = BackupRotation.automaticBackupNamesToDelete(
            existing,
            autoName("2026_12_17_13_00")
        )
        assertEquals(listOf(autoName("2026_12_17_09_00")), toDelete)
        assertFalse(toDelete.contains(manual))
    }

    @Test
    fun `overwriting the same minute backup does not delete an extra backup`() {
        val existing = listOf(
            autoName("2026_12_17_09_00"),
            autoName("2026_12_17_10_00"),
            autoName("2026_12_17_11_00"),
            autoName("2026_12_17_12_00"),
        )
        val toDelete = BackupRotation.automaticBackupNamesToDelete(
            existing,
            autoName("2026_12_17_12_00")
        )
        assertTrue(toDelete.isEmpty())
    }

    @Test
    fun `extra accumulated automatic backups are trimmed to the newest four`() {
        val existing = (0..5).map { autoName("2026_12_17_0${it}_00") }
        val toDelete = BackupRotation.automaticBackupNamesToDelete(
            existing,
            autoName("2026_12_17_06_00")
        )
        assertEquals(
            listOf(
                autoName("2026_12_17_00_00"),
                autoName("2026_12_17_01_00"),
                autoName("2026_12_17_02_00"),
            ),
            toDelete
        )
    }

    @Test
    fun `new backup is never selected for deletion even if its timestamp is oldest`() {
        val newBackup = autoName("2025_01_01_00_00")
        val existing = listOf(
            autoName("2026_12_17_10_00"),
            autoName("2026_12_17_11_00"),
            autoName("2026_12_17_12_00"),
            autoName("2026_12_17_13_00"),
        )
        val toDelete = BackupRotation.automaticBackupNamesToDelete(existing, newBackup)
        assertEquals(listOf(autoName("2026_12_17_10_00")), toDelete)
        assertFalse(toDelete.contains(newBackup))
    }
}
