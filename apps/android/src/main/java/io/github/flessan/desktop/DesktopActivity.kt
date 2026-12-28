package io.github.flessan.desktop

import android.Manifest
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import dev.rune.RuneActivity

/**
 * Android host for flessan/desktop.
 *
 * Git repositories need ordinary filesystem paths (including their .git directory), so the
 * app requests Android's user-controlled shared-storage access instead of trying to treat a
 * document-provider URI as a POSIX path.
 */
class DesktopActivity : RuneActivity() {
    private var storagePromptShown = false
    private var permissionRequestReturned = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestSharedStorageAccess()
    }

    override fun onResume() {
        super.onResume()
        if (permissionRequestReturned) {
            permissionRequestReturned = false
            refreshAfterStoragePermission()
        }
    }

    private fun hasSharedStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun refreshAfterStoragePermission() {
        if (hasSharedStorageAccess()) {
            Toast.makeText(this, "Shared storage is ready", Toast.LENGTH_SHORT).show()
            // The first bootstrap may have checked repository paths before Android granted access.
            // Recreate once so the store and working-tree watcher load with the new permission.
            recreate()
        } else {
            Toast.makeText(
                this,
                "Storage access is off. Repositories in shared storage cannot be opened yet.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun requestSharedStorageAccess() {
        if (hasSharedStorageAccess() || storagePromptShown) return
        storagePromptShown = true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AlertDialog.Builder(this)
                .setTitle("Allow shared storage")
                .setMessage(
                    "flessan/desktop needs access to folders under /storage/emulated/0 " +
                        "so Git can read and write repository files, including hidden .git data. " +
                        "Android will ask you to enable “Allow access to manage all files” " +
                        "for this app.",
                )
                .setNegativeButton("Not now") { _, _ ->
                    Toast.makeText(
                        this,
                        "Shared-storage repositories need this permission.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                .setPositiveButton("Continue") { _, _ -> openStorageAccessSettings() }
                .show()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            requestPermissions(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                ),
                STORAGE_PERMISSION_REQUEST,
            )
        }
    }

    private fun openStorageAccessSettings() {
        permissionRequestReturned = true
        val appSettings = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        try {
            startActivity(appSettings)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (error: ActivityNotFoundException) {
                Toast.makeText(
                    this,
                    "This Android version does not expose the all-files access screen.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    @Deprecated("Legacy Android storage permission callback.")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == STORAGE_PERMISSION_REQUEST) {
            refreshAfterStoragePermission()
        }
    }

    companion object {
        private const val STORAGE_PERMISSION_REQUEST = 4207
    }
}
