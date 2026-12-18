package io.github.peter5235252.manyfold.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubJsonTest {

    @Test
    fun `parses user and repository payloads`() {
        val user = GitHubJson.parseUser(JSONObject("""{"login":"octocat","name":"The Octocat","avatar_url":"https://x/a.png"}"""))
        assertEquals("octocat", user.login)
        assertEquals("The Octocat", user.name)

        val repo = GitHubJson.parseRepo(
            JSONObject(
                """{"name":"hello","full_name":"octocat/hello","owner":{"login":"octocat"},"description":"demo","private":true,"default_branch":"main","stargazers_count":7,"html_url":"https://github.com/octocat/hello"}""",
            ),
        )
        assertEquals("octocat/hello", repo.fullName)
        assertEquals("octocat", repo.owner)
        assertTrue(repo.isPrivate)
        assertEquals(7, repo.stars)
        assertEquals("main", repo.defaultBranch)
    }

    @Test
    fun `parses issue pull comment and workflow run`() {
        val issue = GitHubJson.parseIssue(
            JSONObject(
                """{"number":12,"title":"Bug","state":"open","user":{"login":"alice"},"body":"Details","labels":[{"name":"bug"}],"comments":2,"html_url":"https://github.com/a/b/issues/12"}""",
            ),
        )
        assertEquals(12, issue.number)
        assertFalse(issue.isPullRequest)
        assertEquals(listOf("bug"), issue.labels)
        assertEquals("alice", issue.author)

        val pull = GitHubJson.parsePull(
            JSONObject(
                """{"number":5,"title":"Fix","state":"open","user":{"login":"bob"},"body":"Patch","draft":true,"head":{"ref":"feature"},"base":{"ref":"main"}}""",
            ),
        )
        assertTrue(pull.isPullRequest)
        assertEquals("feature", pull.headRef)
        assertEquals("main", pull.baseRef)
        assertTrue(pull.draft)

        val comment = GitHubJson.parseComment(JSONObject("""{"user":{"login":"carol"},"body":"LGTM","created_at":"2026-12-18T00:00:00Z"}"""))
        assertEquals("carol", comment.author)
        assertEquals("LGTM", comment.body)

        val run = GitHubJson.parseWorkflowRun(
            JSONObject("""{"id":99,"name":"CI","status":"completed","conclusion":"success","head_branch":"main","event":"push","html_url":"https://x"}"""),
        )
        assertEquals(99L, run.id)
        assertEquals("success", run.conclusion)
    }

    @Test
    fun `parses device flow responses`() {
        val code = GitHubJson.parseDeviceCode(
            JSONObject("""{"device_code":"dev","user_code":"ABCD-1234","verification_uri":"https://github.com/login/device","expires_in":900,"interval":5}"""),
        )
        assertEquals("ABCD-1234", code.userCode)
        assertEquals(5, code.interval)

        val pending = GitHubJson.parseDevicePoll(JSONObject("""{"error":"authorization_pending"}"""))
        assertNull(pending.accessToken)
        assertEquals("authorization_pending", pending.error)

        val token = GitHubJson.parseDevicePoll(JSONObject("""{"access_token":"gho_123","token_type":"bearer"}"""))
        assertEquals("gho_123", token.accessToken)
    }
}
