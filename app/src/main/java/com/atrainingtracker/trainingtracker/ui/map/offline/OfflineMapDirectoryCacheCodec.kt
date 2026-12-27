/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.ui.map.offline

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Pure-JVM JSON serialization and deserialization codec for cached Mapsforge directory listings
 * (`REQ-MAP-072.2`, `REQ-MAP-089.2`).
 */
internal object OfflineMapDirectoryCacheCodec {
    private val SAFE_SUBDIR_REGEX = Regex("^[a-z0-9_-]+/$")
    private val SAFE_MAP_FILE_REGEX = Regex("^[a-z0-9_-]+\\.map$")

    fun serialize(entries: Map<String, ParsedMapsforgeDirectory>): String {
        val root = JSONObject()
        root.put("version", 1)
        val dirsObj = JSONObject()
        for ((dirKey, listing) in entries) {
            val item = JSONObject()
            item.put("fetchedAtMs", listing.fetchedAtMs)
            val subArr = JSONArray()
            listing.subdirectories.forEach { subArr.put(it) }
            item.put("subdirs", subArr)

            val filesArr = JSONArray()
            for (file in listing.files) {
                val fObj = JSONObject()
                fObj.put("name", file.fileName)
                fObj.put("mb", file.approxSizeMb)
                if (file.lastModified.isNotEmpty()) {
                    fObj.put("mod", file.lastModified)
                }
                filesArr.put(fObj)
            }
            item.put("files", filesArr)
            dirsObj.put(dirKey, item)
        }
        root.put("dirs", dirsObj)
        return root.toString()
    }

    fun deserialize(rawJson: String): Map<String, ParsedMapsforgeDirectory> {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
        val dirsObj = root?.optJSONObject("dirs") ?: return emptyMap()
        val result = LinkedHashMap<String, ParsedMapsforgeDirectory>()
        val keys = dirsObj.keys()
        while (keys.hasNext()) {
            val dirKey = OfflineMapDirectoryBrowser.normalizeRelativeDir(keys.next())
            val dirUrl = "${OfflineMapCatalog.MAPSFORGE_V5_BASE_URL}$dirKey"
            val item = if (OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl(dirUrl)) {
                dirsObj.optJSONObject(dirKey)
            } else {
                null
            }
            if (item != null) {
                result[dirKey] = parseDirectoryItem(dirKey, item)
            }
        }
        return result
    }

    private fun parseDirectoryItem(
        dirKey: String,
        item: JSONObject
    ): ParsedMapsforgeDirectory = ParsedMapsforgeDirectory(
        relativeDir = dirKey,
        subdirectories = parseSubdirs(item.optJSONArray("subdirs")),
        files = parseFiles(dirKey, item.optJSONArray("files")),
        fetchedAtMs = item.optLong("fetchedAtMs", 0L)
    )

    private fun parseSubdirs(subArr: JSONArray?): List<String> {
        if (subArr == null) return emptyList()
        val subdirs = ArrayList<String>()
        for (i in 0 until subArr.length()) {
            val sub = subArr.optString(i, "").lowercase(Locale.ROOT)
            if (SAFE_SUBDIR_REGEX.matches(sub)) {
                subdirs.add(sub)
            }
        }
        return subdirs
    }

    private fun parseFiles(dirKey: String, filesArr: JSONArray?): List<ParsedMapsforgeFile> {
        if (filesArr == null) return emptyList()
        val files = ArrayList<ParsedMapsforgeFile>()
        for (i in 0 until filesArr.length()) {
            val fObj = filesArr.optJSONObject(i)
            val name = fObj?.optString("name", "")?.lowercase(Locale.ROOT).orEmpty()
            val fileUrl = "${OfflineMapCatalog.MAPSFORGE_V5_BASE_URL}$dirKey$name"
            val validFile = fObj != null &&
                SAFE_MAP_FILE_REGEX.matches(name) &&
                OfflineMapCatalog.isTrustedMapsforgeUrl(fileUrl)
            if (validFile) {
                files.add(
                    ParsedMapsforgeFile(
                        fileName = name,
                        approxSizeMb = fObj.optInt("mb", 0).coerceAtLeast(0),
                        lastModified = fObj.optString("mod", "")
                    )
                )
            }
        }
        return files
    }
}
