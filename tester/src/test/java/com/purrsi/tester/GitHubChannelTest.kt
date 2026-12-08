package com.purrsi.tester

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubChannelTest {
    private fun cm(author: String, assoc: String, body: String) = GitHubChannel.Comment(1, author, assoc, 0, body)

    @Test fun onlyTheOwnerDrivesThePhone() {
        assertTrue(GitHubChannel.isOwnerCommand(cm("omar", "OWNER", "/dex info"), "omar"))
        assertFalse(GitHubChannel.isOwnerCommand(cm("stranger", "NONE", "/dex info"), "omar"))
        assertFalse(GitHubChannel.isOwnerCommand(cm("helper", "COLLABORATOR", "/dex agent buy"), "omar"))
        assertFalse(GitHubChannel.isOwnerCommand(cm("omar", "CONTRIBUTOR", "/dex info"), "omar"))
        assertFalse(GitHubChannel.isOwnerCommand(cm("omar", "OWNER", "🤖 result for `/dex info`"), "omar"))
        assertFalse(GitHubChannel.isOwnerCommand(cm("omar", "OWNER", "/dex info"), ""))
    }

    @Test fun staleActingCommandsAreSkipped() {
        assertTrue(GitHubChannel.isStaleActing("agent open clock", 3 * 60_000L))
        assertFalse(GitHubChannel.isStaleActing("agent open clock", 30_000L))
        assertFalse(GitHubChannel.isStaleActing("info", 60 * 60_000L))
    }

    @Test fun repoNameIsValidated() {
        assertTrue(GitHubChannel.validRepo("owner/my-repo.x"))
        assertFalse(GitHubChannel.validRepo("owner/../../x"))
        assertFalse(GitHubChannel.validRepo("owner/.."))
        assertFalse(GitHubChannel.validRepo("https://github.com/o/r"))
        assertFalse(GitHubChannel.validRepo("owner/repo?x=1"))
    }
}
