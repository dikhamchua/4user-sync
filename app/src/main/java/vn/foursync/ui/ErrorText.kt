package vn.foursync.ui

import vn.foursync.sync.ErrorCode
import vn.foursync.sync.SyncError

/** A message for the person, with the code to look up in the log. */
fun SyncError.forPerson(): String {
    val missingPermissions = if (code == ErrorCode.NO_PERMISSION) "$detail " else ""
    return "${code.text} $missingPermissions(mã ${code.id})"
}
