package io.carlosgub.klibsmcp

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Extension function to search GitHub repositories tagged as Kotlin Multiplatform libraries.
//
// Deliberately does NOT filter on a fixed `topic:kotlin-multiplatform` qualifier: real KMP
// libraries tag themselves inconsistently (AAY-chart uses "kmp" + "multiplatform" as separate
// topics; HDCharts uses neither, only "compose-multiplatform"). A fixed topic filter silently
// excludes exactly the popular, well-tagged-differently libraries you'd most want to find.
// Biasing the free-text query toward "kotlin multiplatform" and searching name/description/
// topics together is noisier but doesn't miss real candidates.
suspend fun HttpClient.searchKmpRepositories(query: String, minStars: Int): Result<List<GithubRepo>> = runCatching {
    val response = get("https://api.github.com/search/repositories") {
        header("Accept", "application/vnd.github+json")
        header("User-Agent", "klibs-mcp/0.1.0")
        parameter("q", "$query kotlin multiplatform in:name,description,topics")
        parameter("sort", "stars")
        parameter("order", "desc")
        parameter("per_page", 8)
    }.body<GithubSearchResponse>()

    response.items.filter { it.stargazersCount >= minStars }
}

@Serializable
data class GithubSearchResponse(
    val items: List<GithubRepo> = emptyList(),
)

@Serializable
data class GithubRepo(
    val name: String,
    @SerialName("full_name") val fullName: String,
    val description: String? = null,
    @SerialName("html_url") val htmlUrl: String,
    @SerialName("stargazers_count") val stargazersCount: Int,
    @SerialName("pushed_at") val pushedAt: String,
)
