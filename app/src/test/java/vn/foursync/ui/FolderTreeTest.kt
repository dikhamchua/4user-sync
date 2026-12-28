package vn.foursync.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import vn.foursync.sync.Folder

class FolderTreeTest {
    private val camera = Folder("1", "Camera", "DCIM/Camera", 5)
    private val trip = Folder("2", "Đà Lạt", "DCIM/Camera/Đà Lạt", 3)
    private val zalo = Folder("3", "Zalo", "Pictures/Zalo", 2)
    private val zaloOther = Folder("4", "Zalo 2", "Pictures/Zalo 2", 1)
    private val root = Folder("5", "Bộ nhớ trong", "", 1)
    private val tree = FolderTree(listOf(zalo, camera, trip, zaloOther))

    private fun names(path: String) = tree.entries(path).map { it.name }

    @Test fun `the top shows the first level with everything inside counted`() {
        assertEquals(listOf("DCIM", "Pictures"), names(""))
        assertEquals(listOf(8, 3), tree.entries("").map { it.files })
    }

    @Test fun `a folder with photos and subfolders can be opened and ticked by itself`() {
        assertEquals(true, tree.entries("DCIM").single().canOpen)
        assertEquals(listOf(listOf(camera), listOf(trip)), tree.entries("DCIM/Camera").map { it.inside })
    }

    @Test fun `a longer name with the same start is not a subfolder`() {
        assertEquals(listOf("Zalo", "Zalo 2"), names("Pictures"))
        assertEquals(listOf(false, false), tree.entries("Pictures").map { it.canOpen })
    }

    @Test fun `photos outside any folder are shown at the top`() =
        assertEquals(listOf(root), FolderTree(listOf(root, zalo)).entries("").first().inside)

    @Test fun `parent goes up to the top`() =
        assertEquals(listOf("DCIM", "", ""), listOf("DCIM/Camera", "DCIM", "").map(FolderTree::parent))

    @Test fun `folders survive the trip between screens`() =
        assertEquals(listOf(camera, root), listOf(camera, root).pack().unpackFolders())
}
