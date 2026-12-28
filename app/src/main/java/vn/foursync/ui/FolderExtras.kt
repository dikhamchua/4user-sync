package vn.foursync.ui

import vn.foursync.sync.Folder

// Folders travel between screens, and across a screen rotation, as a plain string array.

fun Collection<Folder>.pack(): Array<String> = flatMap { listOf(it.id, it.name, it.path, "${it.count}") }.toTypedArray()

fun Array<String>?.unpackFolders(): List<Folder> =
    orEmpty().toList().chunked(4).map { (id, name, path, count) -> Folder(id, name, path, count.toInt()) }
