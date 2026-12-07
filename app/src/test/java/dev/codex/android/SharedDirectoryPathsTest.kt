package dev.codex.android

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SharedDirectoryPathsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun resolvesUnicodeAndRemovableVolumeFoldersWithoutGuessingMounts() {
        val primary = temporary.newFolder("primary")
        val sd = temporary.newFolder("sd")
        val volumes = mapOf("primary" to primary, "1234-ABCD" to sd)
        assertEquals(File(primary, "Documents/我的项目 space"), SharedDirectoryPaths.fromDocumentId("primary:Documents/我的项目 space", volumes))
        assertEquals(File(sd, "Projects/demo"), SharedDirectoryPaths.fromDocumentId("1234-ABCD:Projects/demo", volumes))
        assertThrows(IllegalStateException::class.java) { SharedDirectoryPaths.fromDocumentId("unmounted:Projects", volumes) }
    }

    @Test fun rejectsVolumeRootsTraversalAndAndroidPrivateDirectories() {
        val volumes = mapOf("primary" to temporary.newFolder("primary"))
        for (id in listOf("primary:", "primary:/", "primary:../secret", "primary:a/../b", "primary:./b",
            "primary:a//b", "primary:a\\b", "primary:a\u0000b", "primary:Android/data/app", "primary")) {
            assertThrows(id, IllegalArgumentException::class.java) { SharedDirectoryPaths.fromDocumentId(id, volumes) }
        }
    }

    @Test fun descendantsStayInsideSelectedFolders() {
        val root = temporary.newFolder("selected")
        assertEquals(File(root, "child"), SharedDirectoryPaths.descendant(File(root, "child").path, root))
        assertEquals(root, SharedDirectoryPaths.descendant(root.path, root))
        assertThrows(IllegalArgumentException::class.java) { SharedDirectoryPaths.descendant(root.path + "-other/file", root) }
        assertThrows(IllegalArgumentException::class.java) { SharedDirectoryPaths.descendant(root.path + "/../outside", root) }
    }

    @Test fun sharedChatRootsCreateDistinctChildrenAndKeepExistingFiles() {
        val home = temporary.newFolder("home")
        val external = temporary.newFolder("external")
        File(external, "keep.txt").writeText("keep")
        val path = "/storage/emulated/0/Documents/Chats"
        val store = ProjectlessWorkspaceStore(home) { candidate ->
            require(isWithinDirectory(candidate, path))
            File(external, candidate.removePrefix(path).trimStart('/'))
        }
        assertEquals(path, store.prepareDirectory(path))
        val first = store.create(path)
        val second = store.create(path)
        assertNotEquals(first, second)
        assertTrue(File(external, first.substringAfterLast('/')).isDirectory)
        assertTrue(File(external, second.substringAfterLast('/')).isDirectory)
        assertEquals("keep", File(external, "keep.txt").readText())
        assertTrue(home.listFiles()!!.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { store.prepareDirectory(path, listOf("$path/project")) }
        assertTrue(ProjectlessSettings().withDirectory(path).contains(first))
    }
}
