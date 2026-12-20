# BlockComet Core

An independent Minecraft: Java Edition launcher core, written from scratch in Kotlin. It is the start of the engine that will let BlockComet stop depending on Copper and MojoLauncher.

## Where the code comes from
Most of this repo is written from scratch, using Mojang's public version JSON format and documented launch arguments.

One file is **taken from Copper-Android** (LGPL-3.0): `CopperMicrosoftLogin.kt`, the Microsoft sign-in. It keeps its license header, and the notice and license text are in `third-party/`. Everything else is Apache-2.0.

## What works now (phase 1)
- Version manifest and version JSON (modern `arguments` and legacy `minecraftArguments`)
- Rule evaluation (os, arch, features), including Android as `linux/arm64`
- Library resolution: Mojang downloads, legacy natives, Maven-style loader libraries
- Loader profiles (`inheritsFrom`), so Fabric-style profiles merge with vanilla
- Verified, parallel downloads (SHA-1) for client, libraries and assets
- Launch command builder
- Microsoft sign-in from Copper (browser flow with redirect, ported to Kotlin, LGPL-3.0, with attribution)
- Accounts: offline accounts and Microsoft sign-in (device code flow, Xbox Live, XSTS, Minecraft profile), with refresh. Works with an Azure client id or with the older id `00000000402b5328` (live.com endpoints, picked automatically)
- Ely.by and any authlib-injector server (login, 2FA as `password:code`, refresh, validate) plus automatic download of authlib-injector
- Local (offline) accounts with the game's name rules
- Java runtime manager: picks the Java version a game needs and installs a desktop JRE (own `.tar.gz` reader)
- CLI: `gradle run --args="prepare 1.20.1 ./mc --no-assets"`

## Roadmap
1. **Core** (this repo): versions, libraries, assets, launch command. Runs and is tested on any JVM.
2. **Accounts** (done, needs your own Azure client id for Microsoft sign-in).
3. **Runtime manager** (done for desktop; Android runtimes come with the shell).
4. **Android shell**: the app that runs the core on a phone.
5. **Native bridge**: the part that lets the game draw and take input on Android. This is the hard part; it stays on upstream components until we have a replacement that works on real devices.

## License
Apache-2.0.
