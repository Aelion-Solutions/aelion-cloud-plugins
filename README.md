<p align="center">
  <img width="778" height="270" alt="aelion-cloud-aero" src="https://github.com/user-attachments/assets/47ab4913-b031-4341-a31a-9a8c426501a0" />
</p>

# Aelion Cloud Plugins

First-party Paper/Spigot plugins that complement [Aelion Cloud](https://github.com/Aelion-Solutions/aelion-cloud) and expand the servers with more Cloud features.

In normal cases you don't have to download these manually. This repo is for transparency.

## Modules

| Module | Release asset | Platform |
|--------|---------------|----------|
| `plugins-common` | (library) | Shared helpers (Java 8) |
| `signs-bukkit-shared` | (library) | Signs logic (Java 8 / Spigot 1.8 API) |
| `signs-bukkit-1_8` | `aelion-signs-bukkit-1_8-<ver>.jar` | MC 1.8–1.12.2 |
| `signs-bukkit-1_13` | `aelion-signs-bukkit-1_13-<ver>.jar` | MC 1.13–1.16.5 |
| `signs-paper-1_17` | `aelion-signs-paper-1_17-<ver>.jar` | MC 1.17–1.20.6 |
| `signs-paper-1_21` | `aelion-signs-paper-1_21-<ver>.jar` | MC 1.21.x |
| `signs-paper-26` | `aelion-signs-paper-26-<ver>.jar` | Paper 26.x |
| `npcs-paper` | `aelion-npcs-<ver>.jar` | Paper 1.21.x (legacy / experimental) |

## Build
Releases build artifacts automatically. If you want to build locally, note that `com.aelion.aero:aero-api` is resolved from `mavenLocal()` first, then GitHub Packages (`maven.pkg.github.com/Aelion-Solutions/aelion-aero`, which requires a GitHub token with `read:packages` in `.env` — see `.env.example`).

To build locally without a GitHub Packages token, publish `aero-api` to your local Maven repository from [`aelion-aero`](https://github.com/Aelion-Solutions/aelion-aero) first:

```bash
./gradlew :aero-api:publishToMavenLocal
```

## Cloud Installation - How it works

Aelion Cloud Panel connects to this repo via HTTP/S and fetches the latest released compat yaml file to determine what to download.
Based on server requirements it caches and installs the plugin(s) automatically.

## License

Licensed under the **GNU Affero General Public License v3.0 (`AGPL-3.0-only`)** — see [`LICENSE`](LICENSE).

Commercial licenses are available separately from Aelion Solutions for closed-source modifications or commercial hosting integrations.

Contributions are subject to [`CLA.md`](CLA.md).
