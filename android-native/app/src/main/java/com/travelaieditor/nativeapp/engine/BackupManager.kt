package com.travelaieditor.nativeapp.engine

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * v8.0 Cross-Device Draft & AestheticMemory ZIP Backup/Restore Manager:
 * Exports all drafts + learned AestheticMemory preferences into a single portable .zip file,
 * so switching to any future higher-end Android phone restores 100% of your brain & projects!
 */
object BackupManager {

    private const val MEMORY_PREFS = "travel_ai_aesthetic_memory"

    fun exportBackupZip(context: Context, outStream: OutputStream): Int {
        var entryCount = 0
        ZipOutputStream(outStream).use { zos ->
            // 1. Export all SharedPreferences from AestheticMemory
            val sp = context.getSharedPreferences(MEMORY_PREFS, Context.MODE_PRIVATE)
            val memJson = JSONObject()
            sp.all.forEach { (k, v) ->
                if (v != null) memJson.put(k, v)
            }
            zos.putNextEntry(ZipEntry("aesthetic_memory.json"))
            zos.write(memJson.toString().toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            entryCount++

            // 2. Export all Draft JSON files under filesDir/drafts (or root draft_*.json)
            val draftDirs = listOf(File(context.filesDir, "drafts"), context.filesDir)
            val seen = mutableSetOf<String>()
            draftDirs.forEach { dir ->
                dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.forEach { f ->
                    val relName = if (dir.name == "drafts") "drafts/${f.name}" else "root/${f.name}"
                    if (seen.add(relName)) {
                        zos.putNextEntry(ZipEntry(relName))
                        zos.write(f.readBytes())
                        zos.closeEntry()
                        entryCount++
                    }
                }
            }
        }
        return entryCount
    }

    fun restoreBackupZip(context: Context, inStream: InputStream): Int {
        var restored = 0
        val sp = context.getSharedPreferences(MEMORY_PREFS, Context.MODE_PRIVATE)
        val editor = sp.edit()
        val draftsDir = File(context.filesDir, "drafts").apply { if (!exists()) mkdirs() }

        ZipInputStream(inStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                val bytes = zis.readBytes()
                if (name == "aesthetic_memory.json") {
                    val obj = JSONObject(String(bytes, Charsets.UTF_8))
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        when (val v = obj.get(k)) {
                            is Boolean -> editor.putBoolean(k, v)
                            is Int -> editor.putInt(k, v)
                            is Long -> editor.putLong(k, v)
                            is Double -> editor.putFloat(k, v.toFloat())
                            is String -> editor.putString(k, v)
                        }
                    }
                    restored++
                } else if (name.startsWith("drafts/") && name.endsWith(".json") && !name.contains("..")) {
                    val safeName = name.removePrefix("drafts/").substringAfterLast("/")
                    File(draftsDir, safeName).writeBytes(bytes)
                    restored++
                } else if (name.startsWith("root/") && name.endsWith(".json") && !name.contains("..")) {
                    val safeName = name.removePrefix("root/").substringAfterLast("/")
                    File(context.filesDir, safeName).writeBytes(bytes)
                    restored++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        editor.apply()
        return restored
    }

    fun exportToUri(context: Context, uri: Uri): Result<Int> = runCatching {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            exportBackupZip(context, out)
        } ?: error("無法寫入備份檔案")
    }

    fun restoreFromUri(context: Context, uri: Uri): Result<Int> = runCatching {
        context.contentResolver.openInputStream(uri)?.use { inp ->
            restoreBackupZip(context, inp)
        } ?: error("無法讀取備份檔案")
    }
}
