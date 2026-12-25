package io.github.ngosen.android

import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.ParcelFileDescriptor

/**
 * Hands Android the automatic copy. It runs inside the keyboard's process when that is alive, and
 * without [NgoSenApp] when a copy comes back, so then it only makes room for the file.
 */
class BackupAgent : android.app.backup.BackupAgent() {
    override fun onCreate() {
        AutoBackup(this).makeFolder()
    }

    override fun onFullBackup(data: FullBackupDataOutput) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val flags = data.transportFlags
        // To another phone by cable the user's own file goes; nothing here is made for an iPhone.
        if (flags and FLAG_DEVICE_TO_DEVICE_TRANSFER != 0 || flags and TO_IPHONE != 0) return
        val debug = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val encrypted = flags and FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED != 0 || debug && flags and FAKE_ENCRYPTION != 0
        val copy = AutoBackup(applicationContext).apply { start() }.pack(encrypted) ?: return
        try {
            fullBackupFile(copy, data)
        } finally {
            copy.delete()
        }
    }

    override fun onQuotaExceeded(size: Long, quota: Long) = AutoBackup(this).refused()

    // The older kind of backup, which the manifest turns off.
    override fun onBackup(old: ParcelFileDescriptor?, data: BackupDataOutput?, new: ParcelFileDescriptor?) = Unit

    override fun onRestore(data: BackupDataInput?, version: Int, new: ParcelFileDescriptor?) = Unit

    private companion object {
        // FLAG_CROSS_PLATFORM_DATA_TRANSFER_IOS, newer than some phones.
        const val TO_IPHONE = 8

        // What the emulator's test transport says in place of real encryption.
        const val FAKE_ENCRYPTION = 1 shl 31
    }
}
