package io.github.flessan.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GitHubEndpointTest {
    @Test
    fun githubComWebUrlMapsToCanonicalApiRoot() {
        assertEquals(GitHubApi.GITHUB_COM_API, GitHubApi.normalizeEndpoint("https://github.com"))
    }

    @Test
    fun githubApiRootIsIdempotent() {
        val normalized = GitHubApi.normalizeEndpoint("https://github.com")
        assertEquals(GitHubApi.GITHUB_COM_API, normalized)
        assertEquals(normalized, GitHubApi.normalizeEndpoint(normalized))
        assertEquals(normalized, GitHubApi.normalizeEndpoint("https://api.github.com/"))
    }

    @Test
    fun githubApiVersionPathIsCanonicalized() {
        assertEquals(
            GitHubApi.GITHUB_COM_API,
            GitHubApi.normalizeEndpoint("https://api.github.com/api/v3"),
        )
    }

    @Test
    fun enterpriseEndpointGetsApiVersionOnce() {
        val first = GitHubApi.normalizeEndpoint("https://github.example.com")
        assertEquals("https://github.example.com/api/v3", first)
        assertEquals(first, GitHubApi.normalizeEndpoint(first))
    }

    @Test
    fun existingEnterpriseApiPathIsPreserved() {
        assertEquals(
            "https://github.example.com/enterprise/api/v3",
            GitHubApi.normalizeEndpoint("https://github.example.com/enterprise/api/v3"),
        )
    }

    @Test
    fun insecureAndCredentialBearingEndpointsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            GitHubApi.normalizeEndpoint("http://github.example.com")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GitHubApi.normalizeEndpoint("https://user:password@github.example.com")
        }
    }
}
