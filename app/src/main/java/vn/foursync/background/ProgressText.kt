package vn.foursync.background

import vn.foursync.sync.Progress

// The same words in the notification and on the main screen.

fun Progress.summary(): String = when {
    waiting -> "Đang chờ mạng, có mạng sẽ tự chạy tiếp"
    total == 0 -> "Đang chuẩn bị"
    else -> "$percent% · ${countLine()}"
}

fun Progress.countLine(): String = when {
    total == 0 -> ""
    album.isEmpty() -> "$done/$total file"
    else -> "$done/$total file, album $album"
}

/** One line per file that is being checked or sent. */
fun Progress.fileLines(): List<String> = files.map { "${if (checking) "Đang kiểm tra " else ""}${it.name}: ${it.percent}%" }
