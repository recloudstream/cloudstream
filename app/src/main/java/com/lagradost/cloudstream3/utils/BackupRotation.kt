package com.lagradost.cloudstream3.utils

internal object BackupRotation {
    const val MAX_AUTOMATIC_BACKUPS = 4
    const val MANUAL_BACKUP_PREFIX = "CS3_Backup_"
    const val AUTOMATIC_BACKUP_PREFIX = "CS3_AutoBackup_"

    private val automaticBackupNameRegex =
        Regex("""^CS3_AutoBackup_[0-9]{4}_[0-9]{2}_[0-9]{2}_[0-9]{2}_[0-9]{2}\.txt$""")

    fun isAutomaticBackupName(name: String): Boolean {
        return automaticBackupNameRegex.matches(name)
    }

    fun backupDisplayName(automatic: Boolean, date: String): String {
        return if (automatic) "$AUTOMATIC_BACKUP_PREFIX$date" else "$MANUAL_BACKUP_PREFIX$date"
    }

    fun backupFileName(automatic: Boolean, date: String): String {
        return "${backupDisplayName(automatic, date)}.txt"
    }

    /**
     * Selects old automatic backup files to delete so that at most [maxAutomaticBackups]
     * automatic backups remain after [newBackupName] is written. Manual backups and names
     * that do not exactly match the automatic backup format are never selected.
     */
    fun automaticBackupNamesToDelete(
        existingNames: Collection<String>,
        newBackupName: String,
        maxAutomaticBackups: Int = MAX_AUTOMATIC_BACKUPS,
    ): List<String> {
        require(maxAutomaticBackups > 0)
        val existingAutomaticNames = existingNames.filter(::isAutomaticBackupName).distinct()
        val totalAutomaticCount = (existingAutomaticNames + newBackupName)
            .filter(::isAutomaticBackupName)
            .distinct()
            .size
        val overflow = totalAutomaticCount - maxAutomaticBackups
        if (overflow <= 0) return emptyList()

        // Timestamps use a fixed-width format, so lexicographic order is chronological order.
        return existingAutomaticNames
            .filter { it != newBackupName }
            .sorted()
            .take(overflow)
    }
}
