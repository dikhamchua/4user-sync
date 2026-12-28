package vn.foursync.data

import vn.foursync.sync.ErrorCode
import vn.foursync.sync.SyncError

/** Checks address, key and permissions without changing anything on the server. */
object ConnectionTest {
    private val NEEDED = listOf("asset.upload", "album.read", "album.create", "albumAsset.create")

    /** Returns the Immich version, or throws the SyncError that explains what is wrong. */
    fun run(client: ImmichClient): String {
        val version = client.version()
        client.albums()
        client.check(listOf("0".repeat(40))) // proves asset.upload
        val granted = client.keyPermissions() ?: return version
        val missing = if ("all" in granted) emptyList() else NEEDED - granted.toSet()
        if (missing.isNotEmpty()) throw SyncError(ErrorCode.NO_PERMISSION, "Cần thêm: ${missing.joinToString()}")
        return version
    }
}
