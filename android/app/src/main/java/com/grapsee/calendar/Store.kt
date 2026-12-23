package com.grapsee.calendar

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

class Store internal constructor(context: Context, filename: String) {
    constructor(context: Context) : this(context, "calendar-v1.json")

    private val file = AtomicFile(File(context.noBackupFilesDir, filename))
    internal val backups = CalendarLocalBackups(File(context.noBackupFilesDir, "$filename.backups"))
    internal val workspace = CalendarWorkspaceStore(File(context.noBackupFilesDir, "$filename.workspace.json"))
    internal fun storageBytes(): Long = file.baseFile.length() + workspace.storageBytes()

    fun load(): List<Entry> {
        val s =
            try {
                file.openRead().bufferedReader().use { it.readText() }
            } catch (e: FileNotFoundException) {
                if (file.baseFile.exists()) throw e
                return emptyList()
            }
        return Codec.decode(s)
    }

    fun save(items: List<Entry>) {
        val bytes = Codec.encode(items).toByteArray(Charsets.UTF_8)
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}
