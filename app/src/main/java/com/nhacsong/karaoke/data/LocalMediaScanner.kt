package com.nhacsong.karaoke.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.nhacsong.karaoke.model.Song
import com.nhacsong.karaoke.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class LocalMediaScanner(private val context: Context) {

    private val mediaExtensions = setOf("mp4", "mkv", "webm", "avi", "mov", "mp3", "m4a", "flac", "wav")

    suspend fun scanAll(): List<Song> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, Song>()

        scanMediaStoreVideo(found)

        val roots = mutableListOf<File>()
        Environment.getExternalStorageDirectory()?.let { roots.add(it) }
        listOf("/storage", "/mnt").forEach { base ->
            File(base).listFiles()?.forEach { dir ->
                if (dir.isDirectory &&
                    dir.name != "self" &&
                    dir.name != "emulated" &&
                    dir.name != "asec" &&
                    dir.name != "obb" &&
                    dir.canRead()
                ) {
                    roots.add(dir)
                }
            }
        }

        roots.forEach { root ->
            val label = if (root.absolutePath.contains("emulated") || root.absolutePath.contains("sdcard0")) {
                "Bộ nhớ"
            } else {
                "USB (${root.name})"
            }
            scanDirectory(root, label, found, depth = 0)
        }

        found.values.toList()
    }

    private fun scanMediaStoreVideo(target: MutableMap<String, Song>) {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.ARTIST,
            MediaStore.Video.Media.DATA
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.TITLE} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.ARTIST)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol) ?: "Video Karaoke"
                    val artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" } ?: "Offline"
                    val path = cursor.getString(dataCol) ?: ""
                    val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString())
                    val key = path.ifBlank { uri.toString() }
                    target[key] = Song(
                        id = "vid_$id",
                        title = title,
                        artist = artist,
                        sourceType = SourceType.LOCAL_VIDEO,
                        uri = uri.toString(),
                        sourceLabel = if (path.contains("usb", ignoreCase = true) || path.contains("udisk", ignoreCase = true)) "USB" else "Bộ nhớ"
                    )
                }
            }
        }
    }

    private fun scanDirectory(
        dir: File,
        sourceLabel: String,
        target: MutableMap<String, Song>,
        depth: Int
    ) {
        if (depth > 4 || !dir.exists() || !dir.canRead()) return
        val files = dir.listFiles() ?: return
        for (file in files) {
            if (file.isDirectory) {
                if (!file.name.startsWith(".") && file.name != "Android") {
                    scanDirectory(file, sourceLabel, target, depth + 1)
                }
            } else {
                val ext = file.extension.lowercase(Locale.ROOT)
                val path = file.absolutePath
                if (ext in mediaExtensions && !target.containsKey(path)) {
                    target[path] = Song(
                        id = "file_${path.hashCode()}",
                        title = file.nameWithoutExtension,
                        artist = sourceLabel,
                        sourceType = SourceType.LOCAL_VIDEO,
                        uri = Uri.fromFile(file).toString(),
                        sourceLabel = sourceLabel
                    )
                }
            }
        }
    }
}
