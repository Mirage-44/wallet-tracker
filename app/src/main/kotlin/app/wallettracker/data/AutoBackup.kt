package app.wallettracker.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Writes the backup file into the folder the user picked (Android's folder picker,
 * no storage permission). Runs when the app goes to the background and a backup is due,
 * or when the user taps "Back up now".
 *
 * There is only ever ONE file, [FILE_NAME] (the user's choice): each backup replaces the last one.
 * To never be left without a good backup, the new file is written under a temporary name and
 * read back to check it; only then are the old file(s) deleted and the new one renamed.
 */
object AutoBackup {
    const val FILE_NAME = "wallet-tracker-backup.json"
    private const val TEMP_NAME = "wallet-tracker-backup-new.json"

    /** Files this feature made (older versions kept up to 10 dated files). Manual exports aren't touched. */
    private fun isOurs(name: String) =
        name.endsWith(".json") && (name.startsWith("wallet-tracker-auto-") || name.startsWith("wallet-tracker-backup"))

    fun isDue(prefs: Prefs, now: Long = System.currentTimeMillis()): Boolean {
        if (prefs.backupUri.value == null) return false
        val interval = when (prefs.backupFrequency.value) {
            BackupFrequency.DAILY -> 24L * 3600_000
            BackupFrequency.WEEKLY -> 7L * 24 * 3600_000
        }
        val since = now - prefs.lastBackup.value
        return since >= interval || since < 0 // the phone's clock was ahead once: don't wait for that day
    }

    /**
     * The backup file found in a folder this app has never written to (after a new installation, or when another folder
     * is chosen) may be the only copy of the user's data: it's kept under this name instead of being replaced.
     */
    fun keptName(day: java.time.LocalDate) = "wallet-tracker-old-$day.json"


    /** Returns true if a checked backup file was written. [progress] goes from 0 to 1 through the real steps. */
    @Synchronized // "Back up now" and the automatic one never at the same time
    fun run(context: Context, prefs: Prefs, data: AppData, progress: (Float) -> Unit = {}): Boolean {
        val tree = prefs.backupUri.value?.let(Uri::parse) ?: return false
        if (!data.loaded) return false
        return runCatching {
            progress(0.1f)
            val resolver = context.contentResolver
            val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val json = Backup.export(data)

            // A temporary file left by an interrupted run: junk if the final file exists,
            // otherwise it IS the last good backup, so finish its rename instead of deleting it.
            val before = files(resolver, tree)
            before.firstOrNull { it.first == TEMP_NAME }?.let { (_, id) ->
                if (before.any { it.first == FILE_NAME }) delete(resolver, tree, id)
                else runCatching { DocumentsContract.renameDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id), FILE_NAME) }
            }

            // 1. Write the new backup under a temporary name.
            val temp = DocumentsContract.createDocument(resolver, dir, "application/json", TEMP_NAME) ?: error("cannot create")
            resolver.openOutputStream(temp, "wt")!!.use { it.write(json.toByteArray()) }
            progress(0.45f)

            // 2. Read it back: it must restore to the same data, otherwise keep the old backup.
            val check = resolver.openInputStream(temp)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            val back = Backup.import(check)
            require(back.accounts.size == data.accounts.size && back.transactions.size == data.transactions.size) { "check failed" }
            progress(0.75f)

            // 3. The new file is good: remove every older backup, then give the new one the final name.
            val tempId = DocumentsContract.getDocumentId(temp)
            if (prefs.backupWrittenTo != tree.toString()) {
                files(resolver, tree).firstOrNull { it.first == FILE_NAME }?.let { (_, id) ->
                    DocumentsContract.renameDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id), keptName(java.time.LocalDate.now()))
                }
            }
            files(resolver, tree).filter { isOurs(it.first) && it.second != tempId }.forEach { delete(resolver, tree, it.second) }
            progress(0.9f)
            runCatching { DocumentsContract.renameDocument(resolver, temp, FILE_NAME) }

            prefs.setLastBackup(System.currentTimeMillis())
            prefs.backupWrittenTo = tree.toString()
            progress(1f)
            true
        }.getOrDefault(false)
    }

    /** Name and document id of every file in the backup folder. */
    private fun files(resolver: ContentResolver, tree: Uri): List<Pair<String, String>> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val list = mutableListOf<Pair<String, String>>()
        resolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                list += name to c.getString(1)
            }
        }
        return list
    }

    private fun delete(resolver: ContentResolver, tree: Uri, docId: String) {
        runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, docId)) }
    }
}
