# Third-party notices

Wolf Link is an independently written Fabric extension licensed under GPL-3.0-only (see LICENSE).

## Runtime libraries

- **Java-WebSocket 1.6.0** — MIT License. Project: https://github.com/TooTallNate/Java-WebSocket . Distributed as a nested JAR; retain its bundled notices.
- **ZXing core 3.5.3** — Apache License 2.0. Project: https://github.com/zxing/zxing . Distributed as a nested JAR; retain its bundled notices.
- **Gson**, **SLF4J**, **Fabric Loader** and **Fabric API** are supplied by the Minecraft/Fabric runtime, not copied into Wolf Link's source. Their existing licenses apply.

## Build and test tools

- **Gradle wrapper 8.12** — Apache License 2.0; original wrapper headers are retained. The distribution and wrapper are SHA-256 pinned.
- **Fabric Loom 1.9.2** — build tool only.
- **JUnit 5.11.4** — test dependencies only; not embedded in the mod JAR.

## Reviewed projects and protocol documents

- **StarRailExpress** (GPL-3.0-only): reviewed for the existing S2C elimination/match notifications and client-synchronized role/mode state. The client-only mod observes these existing messages without bundling SRE classes, replacing its handlers, or requiring a server addon. StarRailExpress remains an optional recommended client mod. https://github.com/catmoon-train/StarRailExpress
- **Dungeon-Minecraft** (All Rights Reserved): reviewed as a behavioral reference for embedding a WebSocket server and pairing through the DG-Lab App. Its source, artwork and expression were not copied. https://github.com/zly2006/Dungeon-Minecraft
- **DG-Lab Bluetooth protocol**: reviewed for device behavior, units, pulse timing, and distinctions between device versions. This mod's transport uses the official App Socket interface rather than implementing direct Bluetooth. Protocol documentation notes a separate authorization requirement for commercial use. https://github.com/dungeonlab-open/dglab-bluetooth-protocol
- **DG-Lab WebSocket server documentation**: used as the wire-protocol reference. https://github.com/dungeonlab-open/dglab-websocket-server

The downloaded reference repositories remain in separate project directories and are not included in Wolf Link's distribution.
