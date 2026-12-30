# Changelog

## Unreleased

### Added

- MCP tools `open_diagram` and `close_diagram`, so AI clients can work on diagrams that are not open yet; only diagram files inside the projects open in the IDE can be opened (#443)
- Diagrams changed on disk by another tool (e.g. a CLI) are reloaded in the open editor; an edit that is still being saved is kept (#7).

### Changed

- New editable SVG and PNG diagrams are named `<name>.drawio.svg` and `<name>.drawio.png`, unless the typed name already ends with `.svg` or `.png`.

## 0.2.8 - 2026-08-14

### Fixed

- Avoid usage of internal JetBrains APIs so plugin can be released to the marketplace.

## 0.2.7 - 2026-08-14

### Fixed

- Support IntelliJ IDEA 2026.2.0.1, including its JCEF module and resource handler API (thanks to @wuyunYRX in #407).

### Added

- MCP (Model Context Protocol) server integration for AI assistant interaction (thanks to @ascheman in #382)
  - `list_diagrams` tool to list all open diagrams
  - `get_diagram_by_id` tool to retrieve diagram content with decoded XML
  - `update_diagram` tool to modify diagrams programmatically
- MCP Streamable HTTP Transport via `/mcp` JSON-RPC 2.0 endpoint
- Per-IDE port assignment: each JetBrains IDE type gets a unique port offset
  - IntelliJ IDEA: base port (default 8765)
  - WebStorm: base + 1, PyCharm: base + 2, GoLand: base + 3, etc.
- Environment variable support:
  - `DIAGRAMS_NET_MCP_PORT_<CODE>` for per-IDE port override
  - `DIAGRAMS_NET_MCP_PORT_CURRENT` exported for Claude Code discovery
- Python wrapper script (`mcp-server-wrapper.py`) for stdio transport clients

## 0.2.6 - 2024-07-02

### Fixed

- don't parse large XML files to avoid OOM (#304)
- don't load parts of the editor app twice (#301)

## 0.2.5 - 2024-05-04

### Changed

- minimum IntelliJ platform version supported is now 2023.3.1
- update to draw.io 22.1.22

### Fixed

- prevent blank preview (#298)
- prevent warning about EDT/BGT needs to be chosen (#297)

## 0.2.4 - 2023-06-24

### Fixed

- support IntelliJ 2023.2 platform (#234)
- minimum IntelliJ platform version supported is now 2023.1.1

## 0.2.3 - 2023-04-22

### Fixed

- off-screen rendering now always disabled for old Linux/macOS versions and not configurable (#212)

## 0.2.2 - 2023-03-29

### Fixed

- undo off-screen rendering as it interferes with keyboard access on Linux/macOS (#212)

## 0.2.1 - 2023-02-25

### Added

- support for off-screen rendering and DevTools for the preview (#201)
- re-implement dark mode (#185)

## 0.2.0 - 2023-02-15

### Fixed

- support for IntelliJ 2022.3 (#201)

## 0.1.14 - 2022-11-15

### Fixed

- rework diagrams.net XML files recognition (#179)

## 0.1.13 - 2022-11-10

### Changed

- recognize diagrams.net XML files by their content (#178)
- Update to Diagrams.net 20.5.3

## 0.1.12 - 2021-12-11

### Changed

- update minimum required version to 2021.1
- Update to Diagrams.net 15.5.4 (#108)

### Fixed

- add XML header for SVG files (#113)

## 0.1.11 - 2021-07-20

### Fixed

- fix empty preview in Markdown or AsciiDoc editor being empty after editing a diagrams.net diagram (#87)

## 0.1.10 - 2021-07-20

### Fixed

- allow DTDs for draw.io content, but don't download load them if they are remote (#83)

## 0.1.9 - 2021-07-19

### Fixed

- don't resolve external DTDs and other references when checking an SVG for draw.io content (#83)

## 0.1.8 - 2021-06-06

### Added

- Theme of editor can be configured via plugin's settings (#65)

### Changed

- Update to Diagrams.net 14.7.4

## 0.1.7 - 2021-04-27

### Changed

- Update to Diagrams.net 14.6.6

### Fixed

- fix menu ID to avoid clash with AsciiDoc plugin (#48)

## 0.1.6 - 2021-04-24

### Added

- Autodetect editable diagrams.net files (#48)
- Entries in create new file context menu for diagrams.net including an empty template for editable SVG, editable PNG and XML (#48)

### Changed

- Update to Diagrams.net 14.6.0
- Migration to JDK 11 / Project requires minimum 2020.3

## 0.1.5 - 2021-03-01

### Changed

- PR#59 - Restored compatibility with latest version of IntelliJ (2021.1 EAP)

## 0.1.4 - 2021-01-01

### Changed

- PR#41 - Allow the plugin to be installed on more recent IDE builds
- Vendor-URL updated

## 0.1.3 - 2020-12-23

### fixed

- keyboard shortcuts (#40)

## 0.1.2

### Added

- draw.io theme adopts to IntelliJ darcula

## 0.1.1

### fixed

- SVG handling

## 0.1.0

### Added

- MVP
- load *.(drawio|dio)(.svg|.png|) in editor
- support dark theme for darcula
- autosave
