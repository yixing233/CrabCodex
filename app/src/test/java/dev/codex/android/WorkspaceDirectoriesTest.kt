package dev.codex.android

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceDirectoriesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun createsSeparateWorkspacesAndPreservesExistingFiles() {
        val home = temporary.newFolder("home")
        val store = ProjectlessWorkspaceStore(home)
        val root = store.prepareDirectory(" ~/会话// ")
        assertEquals("/root/会话", root)
        File(home, "会话/keep.txt").writeText("existing")
        val first = store.create(root)
        val second = store.create(root)
        assertNotEquals(first, second)
        for (cwd in listOf(first, second)) {
            assertTrue(File(home, cwd.removePrefix("/root/")).isDirectory)
            assertEquals(root, cwd.substringBeforeLast('/'))
        }
        assertEquals("existing", File(home, "会话/keep.txt").readText())
    }

    @Test fun rejectsMissingConfigurationTraversalAndProjectOverlap() {
        val home = temporary.newFolder("home")
        val store = ProjectlessWorkspaceStore(home)
        assertThrows(IllegalStateException::class.java) { store.create("") }
        listOf("", "relative", "/tmp/chats", "/root", "~/../outside", "~/chats/../projects", "~/.codex/chats",
            "~/a\\b", "~/a\u0000b", "~/projects", "~/projects/chats").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { store.prepareDirectory(it) }
        }
        for (path in listOf("~/work", "~/work/project", "~/work/project/chats")) {
            assertThrows(IllegalArgumentException::class.java) { store.prepareDirectory(path, listOf("/root/work/project")) }
        }
        assertTrue(home.listFiles().orEmpty().isEmpty())
        assertEquals("/root/projects-chat", store.prepareDirectory("~/projects-chat"))
    }

    @Test fun rejectsFileAsDirectoryWithoutChangingIt() {
        val home = temporary.newFolder("home")
        File(home, "chats").writeText("keep")
        assertThrows(IllegalStateException::class.java) { ProjectlessWorkspaceStore(home).prepareDirectory("~/chats") }
        assertEquals("keep", File(home, "chats").readText())
    }

    @Test fun changingDirectoryRetainsOldMembershipAfterReload() {
        val settings = ProjectlessSettings().withDirectory("/root/chats").withDirectory("/root/new-chats")
        val restored = ProjectlessSettings.decode(settings.encode())
        assertEquals(settings, restored)
        assertEquals("/root/new-chats", restored.directory)
        assertTrue(restored.contains("/root/chats/chat-old"))
        assertTrue(restored.contains("/root/new-chats/chat-new"))
        assertFalse(restored.contains("/root/chats-project/chat"))
    }

    @Test fun recentsContainOnlyProjectlessChatsAndDoNotTruncateAfterEight() {
        val project = LocalProject("app", "/root/projects/app")
        val root = ProjectlessSettings().withDirectory("/root/chats")
        val recent = (1..12).map { ChatThread("chat-$it", "conversation $it", "/root/chats/chat-$it") }
        val threads = listOf(ChatThread("project-chat", "project", project.cwd),
            ChatThread("nested", "nested", "${project.cwd}/src")) + recent
        val groups = SidebarThreads.group(listOf(project), threads, project.cwd, root)
        assertEquals(recent, groups.recent)
        assertEquals(listOf("project-chat", "nested"), groups.byProject[project.cwd]!!.map { it.id })
        assertEquals(listOf(project), groups.projects)
    }

    @Test fun legacyAndExternalProjectsStayReachableAndUsePathBoundaries() {
        val projects = listOf(LocalProject("app", "/root/projects/app"), LocalProject("nested", "/root/projects/app/nested"))
        val threads = listOf(ChatThread("default", "legacy", "/root/projects"),
            ChatThread("external", "external", "/root/other"),
            ChatThread("prefix", "prefix", "/root/chats-project"),
            ChatThread("nested", "nested", "/root/projects/app/nested/src"),
            ChatThread("old", "old", "/root/old-chats/one"))
        val settings = ProjectlessSettings().withDirectory("/root/old-chats").withDirectory("/root/chats")
        val groups = SidebarThreads.group(projects, threads, "", settings)
        assertEquals(listOf(threads.last()), groups.recent)
        assertEquals("默认项目", groups.projects.first { it.cwd == "/root/projects" }.name)
        assertEquals("nested", groups.byProject["/root/projects/app/nested"]!!.single().id)
        assertEquals(threads.size, groups.recent.size + groups.byProject.values.sumOf { it.size })
        assertFalse(groups.projects.any { isWithinDirectory(it.cwd, "/root/old-chats") })
    }
}
