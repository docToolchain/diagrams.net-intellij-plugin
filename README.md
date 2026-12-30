# Diagrams.net Integration for IntelliJ

[![Build Status (GitHub Workflow Build)](https://github.com/docToolchain/diragrams.net-intellij-plugin/workflows/Build/badge.svg?branch=main)](https://github.com/docToolchain/diragrams.net-intellij-plugin/actions?query=workflow%3ABuild+branch%3Amain)
[![JetBrains Plugins](https://img.shields.io/jetbrains/plugin/v/15635-diagrams-net-integration.svg)](https://plugins.jetbrains.com/plugin/15635-diagrams-net-integration)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/15635-diagrams-net-integration.svg)](https://plugins.jetbrains.com/plugin/15635-diagrams-net-integration)

<!-- Plugin description -->
This unofficial extension integrates [diagrams.net](https://app.diagrams.net/) (formerly known as draw.io) directly into IntelliJ and other JetBrains IDEs based on it like PyCharm, RubyMine and WebStorm.
It supports diagram files with the extensions `.drawio.(svg|png|xml)` and `.dio.(svg|png|xml)`.
It also auto-detects editable PNGs and SVGs created with diagrams.net.

The editor uses an offline version of diagrams.net by default, therefore it works without an internet connection and content stays local in your IDE.
<!-- Plugin description end -->

## About

This plugin is still an early version and experimental.
If you like, you can help to evolve it.

![screenshot](images/drawioscreenshot.jpg)

## Installation

Releases are available on the [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/15635-diagrams-net-integration). 
Use [Install plugin from repository](https://www.jetbrains.com/help/idea/managing-plugins.html#install_plugin_from_repo) to install them.

For pre-releases, either 
- download them from the [GitHub releases](https://github.com/docToolchain/diagrams.net-intellij-plugin/releases) and use [Install plugin from disk](https://www.jetbrains.com/help/idea/managing-plugins.html#install_plugin_from_disk) or 
- add the URL `https://plugins.jetbrains.com/plugins/eap/list?pluginId=15635` as a [custom plugin repository to your IDE](https://www.jetbrains.com/help/idea/managing-plugins.html#repos).

## References

* https://desk.draw.io/support/solutions/articles/16000042544-embed-mode
* https://github.com/jgraph/drawio-integration
* https://github.com/hediet/vscode-drawio

## Authors

[![](https://img.shields.io/twitter/follow/RalfDMueller.svg?style=social)](https://twitter.com/intent/follow?screen_name=RalfDMueller)

[![](https://img.shields.io/twitter/follow/hediet_dev.svg?style=social)](https://twitter.com/intent/follow?screen_name=hediet_dev)

[![](https://img.shields.io/twitter/follow/ahus1de.svg?style=social)](https://twitter.com/intent/follow?screen_name=ahus1de)

[![Mastodon Follow](https://img.shields.io/badge/Mastodon-Follow%20%40ascheman-6364FF?logo=mastodon&style=social)](https://mastodon.social/@ascheman)

## Docs

An architecture overview can be found at https://drawio-intellij-plugin.netlify.app/ .

## FAQ

### How do I build and run this project?

For development purpose, clone the project locally and start it with the command

`./gradlew runIde`

This will build the plugin and start an Instance of IntelliJ with the plugin already installed.
You can even start this in debug mode.

### How do I tell my local builds apart?

Set a label, e.g. `export ORG_GRADLE_PROJECT_localVersionLabel=gerd` (or `-PlocalVersionLabel=gerd`).
Builds then get a version like `0.2.9-gerd.456.644fa5c.mc813958`: the commit count, the commit, and the `origin/main` commit it is based on.
`.dirty` at the end marks uncommitted changes.
The IDE's plugin list shows this version.

### How do I test the plugin with a different IDE (PyCharm, WebStorm, GoLand, etc.)?

Use the `runTestIde` task to run the plugin in an external IDE installation with fully isolated configuration:

```bash
./gradlew runTestIde -PtestIdePath="$HOME/Applications/PyCharm.app"
```

This creates a separate config directory (`build/test-ide-pycharm/`) that won't interfere with your default IDE settings. See `CLAUDE.md` for more options.

### How do I run the UI tests?

The UI tests in `src/testUi` start a real IDE with the plugin and drive it through the [IDE Starter and Driver](https://github.com/JetBrains/intellij-community/tree/master/tools/intellij.tools.ide.starter.driver) frameworks.

```bash
./gradlew uiTest
```

`uiTest` runs them once per IDE listed in `uiTestPlatformVersions` (`gradle.properties`), each time with the plugin built against that IDE.
By default these are the oldest supported release (IntelliJ IDEA 2026.2) and the newest one (IntelliJ IDEA 2026.3.1).
To run them in other IDEs, pass comma-separated build numbers:

```bash
./gradlew uiTest -PuiTestPlatformVersions=263.8311.190
```

If Docker or Podman is available, `uiTest` runs the tests in a Linux container on a virtual display (`scripts/ui-test-container.sh`).
No IDE window opens, and the test reports and IDE logs land in `build/ui-test/<build>/`.
The first run downloads the container image, Gradle and the IDEs; they are cached in the container volumes `diagrams-net-ui-test-gradle` (shared) and `diagrams-net-ui-test-work-<checksum of the checkout path>` (one per checkout).
Container runs on one machine take turns: a second `./gradlew uiTest` waits with a message until the first one is done, because Gradle cannot hand over the locks of the shared cache between containers.
A lock left behind by a killed run is taken over automatically.

Without a container engine, `uiTest` runs the tests directly (`scripts/ui-test-local.sh`), and IDE windows open.
To always run them directly, switch the container off:

```bash
./gradlew uiTest -PuiTestContainer=false
# or
DIAGRAMS_NET_UI_TEST_CONTAINER=false ./gradlew uiTest
```

`./gradlew testUi` runs the tests directly in the IDE given by `platformVersion` only.
`./gradlew build` and `./gradlew check` do not run the UI tests.

## MCP Integration (Model Context Protocol)

This plugin exposes a Model Context Protocol (MCP) server that allows AI assistants like Claude to interact with diagrams in your IDE.
The MCP server provides tools to list, view, and update diagrams programmatically.

![MCP Architecture](src/docs/arc42/images/intellij-plugin-mcp-server.drawio.svg)

### Features

**Available MCP Tools:**
- `list_diagrams` - List all open diagrams in the IDE
- `open_diagram` - Open a diagram file in the editor and return its ID; only diagram files inside the projects open in this IDE (after resolving symlinks and `..`)
- `close_diagram` - Close the editor of an open diagram
- `get_diagram_by_id` - Get diagram content with **decoded, readable XML**
- `update_diagram` - Replace diagram content and save changes: an `<mxGraphModel>` replaces one page (pass `page` for multi-page diagrams, other pages are kept), a whole `<mxfile>` replaces the file
- `list_pages` - List the pages of an open diagram
- `list_cells` - List the cells of one page compactly (id, parent, label, custom attributes, geometry, style)
- `update_cells` - Change geometry, style, parent or label of existing cells on one page; other pages stay untouched
- `add_cell` - Add a vertex to one page, optionally as `<object>` with custom attributes

The cell tools work on the open editor: draw.io applies the change like a manual edit.
It appears at once, can be undone, and is saved by the editor's autosave in draw.io's own format.

**XML Decoding:**
- Automatically decodes base64+zlib compressed diagram data
- Provides human-readable mxGraphModel XML structure
- No need for MCP clients to implement decompression
- Shows cells, geometry, styles, and connections clearly

**Real-Time Updates:**
- Changes appear immediately in the IntelliJ editor
- Supports SVG, PNG, and XML diagram formats

### Quick Setup

#### 1. Enable MCP Server in IntelliJ

1. Open IntelliJ IDEA Settings (Preferences on macOS)
2. Navigate to: **Settings → Tools → Diagrams.net Integration**
3. Check: **Enable MCP Server**
4. Configure: **MCP Server Port** (default: 8765, plus a per-IDE offset, see [Per-IDE Port Assignment](#per-ide-port-assignment))
5. Click: **Apply** / **OK**

Once enabled, the server starts together with the IDE (as soon as a project is open).
No diagram needs to be open for clients to connect.

#### 2. Configure Your MCP Client

##### Claude Code (Recommended: Direct HTTP)

Claude Code supports HTTP transport directly. Add to `.claude/mcp.json` in your project:

```json
{
  "mcpServers": {
    "diagrams-net-intellij": {
      "type": "http",
      "url": "http://localhost:${DIAGRAMS_NET_MCP_PORT_CURRENT:-8765}/mcp"
    }
  }
}
```

Or via CLI (use single quotes to preserve `${}`):
```bash
claude mcp add --transport http diagrams-net-intellij 'http://localhost:${DIAGRAMS_NET_MCP_PORT_CURRENT:-8765}/mcp'
```

##### Claude Desktop (Requires Wrapper)

Claude Desktop only supports stdio transport. Use the wrapper script.

Add to `~/Library/Application Support/Claude/claude_desktop_config.json` (macOS):

```json
{
  "mcpServers": {
    "diagrams-net-intellij": {
      "command": "python3",
      "args": [
        "/absolute/path/to/diagrams.net-intellij-plugin/mcp-server-wrapper.py"
      ],
      "env": {
        "DIAGRAMS_NET_MCP_PORT": "8765"
      }
    }
  }
}
```

The wrapper acts as a stdio ↔ HTTP proxy, forwarding JSON-RPC messages to the `/mcp` endpoint.

#### Per-IDE Port Assignment

Each JetBrains IDE type automatically gets a unique port to allow running multiple IDEs simultaneously:

| IDE | Product Code | Default Port |
|-----|--------------|--------------|
| IntelliJ IDEA | IC/IU | 8765 (base) |
| WebStorm | WS | 8766 |
| PyCharm | PY/PC | 8767 |
| GoLand | GO | 8768 |
| Rider | RD | 8769 |
| RubyMine | RM | 8770 |
| CLion | CL | 8771 |
| PhpStorm | PS | 8772 |

The offset only applies while the settings keep the default port 8765.
A port entered in the settings is used as-is, for every IDE.
If the port is busy, the server falls back to the next free port (up to 9 ports higher); see below how to find the port actually in use.

#### Finding the Port in Use

- **Settings → Tools → Diagrams.net Integration** shows the server status with the actual port.
- The IDE log (`idea.log`) contains a line `MCP server started successfully on port <port>`.
- Terminals opened inside the IDE see it as `DIAGRAMS_NET_MCP_PORT_CURRENT`.

#### Clients Outside the IDE

`DIAGRAMS_NET_MCP_PORT_CURRENT` only exists in terminals opened inside the IDE.
A client started elsewhere (e.g. a separate terminal) falls back to 8765, which only matches IntelliJ IDEA.
Register one fixed entry per IDE instead, using the ports from the table above:

```bash
claude mcp add --transport http diagrams-net-idea http://localhost:8765/mcp
claude mcp add --transport http diagrams-net-webstorm http://localhost:8766/mcp
claude mcp add --transport http diagrams-net-pycharm http://localhost:8767/mcp
```

#### Environment Variables

| Variable | Description | Default |
|----------|-------------|---------|
| `DIAGRAMS_NET_MCP_PORT` | Base port in IDE settings | `8765` |
| `DIAGRAMS_NET_MCP_PORT_<CODE>` | Override port for specific IDE (e.g., `_WS`, `_PY`) | - |
| `DIAGRAMS_NET_MCP_PORT_CURRENT` | Exported by plugin for Claude Code discovery | - |

**Claude Code Integration:**

The plugin exports `DIAGRAMS_NET_MCP_PORT_CURRENT` to the IDE environment.
Terminals opened in IntelliJ inherit this, so Claude Code can use:

```json
{
  "mcpServers": {
    "diagrams-net-intellij": {
      "type": "http",
      "url": "http://localhost:${DIAGRAMS_NET_MCP_PORT_CURRENT:-8765}/mcp"
    }
  }
}
```

### MCP Streamable HTTP Transport (Direct Access)

The plugin supports the **MCP Streamable HTTP Transport** specification, allowing MCP clients to connect directly via HTTP without the Python wrapper.

**Endpoint:** `POST /mcp`

This endpoint accepts JSON-RPC 2.0 requests and implements the full MCP protocol:
- `initialize` - Start MCP session, returns server capabilities
- `tools/list` - List available tools with JSON Schema
- `tools/call` - Execute a tool (list_diagrams, get_diagram_by_id, update_diagram)
- `ping` - Health check

**Example:**
```bash
# Initialize MCP session
curl -X POST http://localhost:8765/mcp \
  -H "Content-Type: application/json" \
  -d '{
    "jsonrpc": "2.0",
    "id": 1,
    "method": "initialize",
    "params": {
      "protocolVersion": "2024-11-05",
      "capabilities": {},
      "clientInfo": {"name": "test", "version": "1.0"}
    }
  }'

# List available tools
curl -X POST http://localhost:8765/mcp \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc": "2.0", "id": 2, "method": "tools/list"}'

# Call list_diagrams tool
curl -X POST http://localhost:8765/mcp \
  -H "Content-Type: application/json" \
  -d '{
    "jsonrpc": "2.0",
    "id": 3,
    "method": "tools/call",
    "params": {"name": "list_diagrams", "arguments": {}}
  }'
```

For testing, use the included `mcp-test-requests.http` file with IntelliJ's HTTP Client.

## Troubleshooting

### Blank Canvas in IntelliJ 2025.1 and Later

If you see a blank canvas (white/dark screen) instead of the diagrams.net editor in IntelliJ 2025.1 or later versions, this is caused by a known JetBrains bug with JCEF (Java Chromium Embedded Framework) out-of-process mode ([IJPL-184288](https://youtrack.jetbrains.com/issue/IJPL-184288), [IJPL-227022](https://youtrack.jetbrains.com/issue/IJPL-227022)).

**Workaround:**

1. Go to **Help → Edit Custom VM Options...**
2. Add `-Dide.browser.jcef.out-of-process.enabled=false` on a new line
3. Save and restart the IDE

**Note:** This workaround disables the out-of-process mode for JCEF, which may affect memory isolation for browser components. The JetBrains team is working on a fix. See [GitHub issue #340](https://github.com/docToolchain/diagrams.net-intellij-plugin/issues/340) for updates.
