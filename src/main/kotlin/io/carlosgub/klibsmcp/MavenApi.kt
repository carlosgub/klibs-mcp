package io.carlosgub.klibsmcp

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get

// Extension function to confirm a library is really published to Maven Central, and how fresh.
// Reads maven-metadata.xml straight from the repository instead of the Solr search index,
// which lags behind (it can be missing recent releases for days or weeks).
suspend fun HttpClient.checkMavenCentral(groupId: String, artifactId: String): Result<MavenMetadata> = runCatching {
    val groupPath = groupId.replace('.', '/')
    val xml = get("https://repo1.maven.org/maven2/$groupPath/$artifactId/maven-metadata.xml").body<String>()

    val latest = Regex("<latest>(.*?)</latest>").find(xml)?.groupValues?.get(1)
    val release = Regex("<release>(.*?)</release>").find(xml)?.groupValues?.get(1)
    val versions = Regex("<version>(.*?)</version>").findAll(xml).map { it.groupValues[1] }.toList()
    val lastUpdatedRaw = Regex("<lastUpdated>(.*?)</lastUpdated>").find(xml)?.groupValues?.get(1)

    if (latest == null && versions.isEmpty()) {
        error("'$groupId:$artifactId' has no published versions on Maven Central.")
    }

    MavenMetadata(
        groupId = groupId,
        artifactId = artifactId,
        latest = latest ?: release ?: versions.last(),
        totalVersions = versions.size,
        lastUpdated = lastUpdatedRaw?.let(::formatMavenTimestamp) ?: "unknown",
    )
}

data class MavenMetadata(
    val groupId: String,
    val artifactId: String,
    val latest: String,
    val totalVersions: Int,
    val lastUpdated: String,
)

// maven-metadata.xml timestamps look like "20260801132515" (yyyyMMddHHmmss, UTC)
private fun formatMavenTimestamp(raw: String): String {
    if (raw.length < 8) return raw
    val year = raw.substring(0, 4)
    val month = raw.substring(4, 6)
    val day = raw.substring(6, 8)
    return "$year-$month-$day"
}
