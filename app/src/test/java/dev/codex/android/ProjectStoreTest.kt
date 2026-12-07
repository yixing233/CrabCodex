package dev.codex.android

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun createsAndListsUnicodeProjectsWithoutOverwriting() {
        val root = temporary.newFolder("projects")
        val store = ProjectStore(root)
        val created = store.create("我的项目")
        File(root, "我的项目/keep.txt").writeText("existing content")
        assertEquals(listOf(created), store.list())
        assertThrows(IllegalStateException::class.java) { store.create("我的项目") }
        assertEquals("existing content", File(root, "我的项目/keep.txt").readText())
    }

    @Test fun rejectsTraversalAndControlCharacters() {
        val root = temporary.newFolder("projects")
        val store = ProjectStore(root)
        listOf("..", "../outside", "a/b", "a\\b", "bad\u0000name", "", ".").forEach {
            assertThrows(IllegalArgumentException::class.java) { store.create(it) }
        }
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }
}
