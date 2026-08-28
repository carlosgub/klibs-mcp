# klibs-mcp

An MCP server that answers the two questions klibs.io can't automate today:
*is this Kotlin Multiplatform library actually maintained, and is it actually published?*

## Background

This came out of a real migration: [PiggyBank](https://github.com/carlosgub/PiggyBank) moved
its chart rendering off a self-authored library (`kotlinm-charts`) onto a third-party one found
through [klibs.io](https://klibs.io). Picking the replacement meant comparing several
candidates — stars, platform support, whether a README's claims about tap-to-select
interaction were actually true in the shipped code.

klibs.io turned out to have no public API and no MCP server of its own — it's a Next.js app
with no exposed endpoints, so every one of those checks was done by hand: cloning repos,
decompiling published `.aar`s, downloading `-sources.jar` files, grepping for gesture-handling
code. That process is exactly what an MCP server should automate. `klibs-mcp` formalizes the
two steps that actually mattered in that investigation.

## What MCP is, and how this server implements it

The [Model Context Protocol](https://modelcontextprotocol.io) is a JSON-RPC 2.0-based protocol
that lets an AI client (Claude Code, Claude Desktop, the MCP Inspector, etc.) discover and call
"tools" exposed by an external process, without needing to know anything about how those tools
are implemented — it only sees a tool's name, description, and input schema.

This server talks MCP over **stdio**: it opens no network port. A client launches the process
and communicates with it purely through its `stdin`/`stdout` pipes, one JSON-RPC message per
line. That has one hard consequence: **nothing except protocol messages may ever touch
stdout**, or the client's parser breaks. (This bit us once during development — see
[Gotchas](#gotchas-found-along-the-way) below.)

The message flow looks like this:

1. **Handshake.** The client sends `initialize` with its protocol version and capabilities.
   The server replies with its own (`{"tools":{"listChanged":true}}` here), and the client
   confirms with a `notifications/initialized` notification. Only then is the session live.
2. **Discovery.** The client asks `tools/list`. The server returns the two tools below, each
   with its JSON Schema — this is what the model reads to decide when and how to call them.
3. **Execution.** When the model decides to use a tool, the client sends `tools/call` with a
   `name` and `arguments`. That invokes the handler registered via `addTool { request -> ... }`,
   which does a real HTTP call and returns a `CallToolResult`.

There's no session state and nothing is cached — every call is a fresh HTTP request against a
public API.

## Tools

### `search_kmp_candidates(query, minStars?)`

Searches GitHub's repository search API for repos tagged `kotlin-multiplatform` matching a
free-text query (e.g. `"chart"`), sorted by stars descending. Returns, per repo: full name,
star count, description, last-push date, and URL — the same first-pass comparison klibs.io's
own search results page gives you.

### `check_maven_central(groupId, artifactId)`

Confirms a library is *really* published to Maven Central — not just claimed in a README — and
reports the true latest version and how many versions exist in total.

This one reads `maven-metadata.xml` directly from `repo1.maven.org`, rather than querying the
Solr-backed search API at `search.maven.org`. That search index lags behind the actual
repository, sometimes by months: querying it for `io.github.dautovicharis:charts` returned only
2 of the 9 versions actually published, missing the real latest release entirely. Reading the
metadata file straight from the repo gives the ground truth every time.

## Project layout

```
src/main/kotlin/io/carlosgub/klibsmcp/
├── Main.kt              # entry point, just calls runMcpServer()
├── McpKlibsServer.kt     # MCP server setup + both tool registrations
├── GithubApi.kt          # GitHub repository search client
└── MavenApi.kt           # Maven Central metadata client
```

## Running it

Build a fat jar and run it directly — no Gradle in the loop at runtime, since an MCP client
needs a single command it can exec:

```bash
./gradlew shadowJar
java -jar build/libs/klibs-mcp-0.1.0-all.jar
```

### Connect from Claude Code

```bash
claude mcp add klibs -- java -jar /absolute/path/to/build/libs/klibs-mcp-0.1.0-all.jar
```

### Connect from the MCP Inspector

```bash
npx -y @modelcontextprotocol/inspector java -jar build/libs/klibs-mcp-0.1.0-all.jar
```

## Gotchas found along the way

- **`kotlin-logging`'s startup banner writes to stdout, not stderr.** Its first log call prints
  `kotlin-logging: initializing... active logger factory: ...` straight to `System.out`, which
  corrupts the JSON-RPC stream. Fixed by setting
  `KotlinLoggingConfiguration.logStartupMessage = false` as the very first line of
  `runMcpServer()`, before anything else can trigger the logger.
- **Maven Central's search index lags the real repository.** See `check_maven_central` above —
  don't trust `search.maven.org` for "what's the latest version," read `maven-metadata.xml`.
- **GitHub's unauthenticated search API is rate-limited to 60 requests/hour.** Fine for demos
  and occasional use; add a `GITHUB_TOKEN` header if you need more headroom.

## Built with

[MCP Kotlin SDK](https://github.com/modelcontextprotocol/kotlin-sdk) — itself a Kotlin
Multiplatform library, discoverable on klibs.io.
