package io.carlosgub.klibsmcp

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.github.oshai.kotlinlogging.KotlinLoggingConfiguration
import io.ktor.utils.io.streams.asInput
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.io.asSink
import kotlinx.io.buffered
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Starts an MCP server exposing two tools that answer the exact question this session
 * spent hours answering by hand: is this KMP library actually a fit, and is it actually
 * published (not just declared in a README)?
 */
fun runMcpServer() {
    // Must run before anything touches kotlin-logging, or its one-time banner
    // leaks onto stdout and corrupts the JSON-RPC stream MCP clients read.
    KotlinLoggingConfiguration.logStartupMessage = false

    createHttpClient().use { httpClient ->
        val server = Server(
            Implementation(
                name = "klibs-mcp",
                version = "0.1.0",
            ),
            ServerOptions(
                capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = true)),
            ),
        )

        server.registerTools(httpClient)

        val transport = StdioServerTransport(
            System.`in`.asInput(),
            System.out.asSink().buffered(),
        )

        runBlocking {
            val session = server.createSession(transport)
            val done = Job()
            session.onClose { done.complete() }
            done.join()
        }
    }
}

private fun createHttpClient(): HttpClient = HttpClient(CIO) {
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true
                prettyPrint = true
            },
        )
    }
}

private fun Server.registerTools(httpClient: HttpClient) {
    addTool(
        name = "search_kmp_candidates",
        description = "Search GitHub for Kotlin Multiplatform libraries matching a topic " +
            "(e.g. 'chart', 'datetime'). Returns stars, last push date, and repo URL for each " +
            "candidate, so you can compare popularity and maintenance at a glance -- the same " +
            "first pass klibs.io itself does.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("query") {
                    put("type", "string")
                    put("description", "What kind of library to search for, e.g. 'chart'")
                }
                putJsonObject("minStars") {
                    put("type", "integer")
                    put("description", "Only return repos with at least this many stars. Defaults to 0.")
                }
            },
            required = listOf("query"),
        ),
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true),
    ) { request ->
        val query = request.arguments?.get("query")?.jsonPrimitive?.content
            ?: return@addTool CallToolResult(
                content = listOf(TextContent("The 'query' parameter is required.")),
                isError = true,
            )
        val minStars = request.arguments?.get("minStars")?.jsonPrimitive?.int ?: 0

        httpClient.searchKmpRepositories(query, minStars).fold(
            onSuccess = { repos ->
                if (repos.isEmpty()) {
                    CallToolResult(content = listOf(TextContent("No KMP repos found for '$query'.")))
                } else {
                    val text = repos.joinToString("\n---\n") { repo ->
                        """
                            ${repo.fullName}  (${repo.stargazersCount}★)
                            ${repo.description ?: "(no description)"}
                            Last push: ${repo.pushedAt}
                            ${repo.htmlUrl}
                        """.trimIndent()
                    }
                    CallToolResult(content = listOf(TextContent(text)))
                }
            },
            onFailure = { e ->
                CallToolResult(
                    content = listOf(TextContent("GitHub search failed: ${e.message}")),
                    isError = true,
                )
            },
        )
    }

    addTool(
        name = "check_maven_central",
        description = "Confirm a library is actually published to Maven Central (not just claimed " +
            "in a README) and how recently. Takes the Maven groupId and artifactId, e.g. " +
            "g='io.github.dautovicharis' a='charts'.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("groupId") {
                    put("type", "string")
                    put("description", "Maven groupId, e.g. io.github.dautovicharis")
                }
                putJsonObject("artifactId") {
                    put("type", "string")
                    put("description", "Maven artifactId, e.g. charts")
                }
            },
            required = listOf("groupId", "artifactId"),
        ),
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true),
    ) { request ->
        val groupId = request.arguments?.get("groupId")?.jsonPrimitive?.content
        val artifactId = request.arguments?.get("artifactId")?.jsonPrimitive?.content
        if (groupId == null || artifactId == null) {
            return@addTool CallToolResult(
                content = listOf(TextContent("Both 'groupId' and 'artifactId' are required.")),
                isError = true,
            )
        }

        httpClient.checkMavenCentral(groupId, artifactId).fold(
            onSuccess = { meta ->
                val text = "$groupId:$artifactId:${meta.latest}  " +
                    "(latest of ${meta.totalVersions} published versions, last updated ${meta.lastUpdated})"
                CallToolResult(content = listOf(TextContent(text)))
            },
            onFailure = { e ->
                CallToolResult(
                    content = listOf(TextContent("Maven Central lookup failed: ${e.message}")),
                    isError = true,
                )
            },
        )
    }
}
