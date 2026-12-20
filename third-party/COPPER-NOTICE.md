# Code taken from Copper-Android

`src/main/kotlin/dev/blockcomet/core/CopperMicrosoftLogin.kt` is derived from the Microsoft sign-in code of
**Copper-Android** (https://github.com/CopperLauncher/Copper-Android), commit `6e1057b`, which is licensed under the
**GNU Lesser General Public License v3.0** (`third-party/LICENSE-LGPL-3.0`).

Original files:
- `app_mojo/src/main/java/git/artdeell/mojo/authenticator/impl/MicrosoftBackgroundLogin.java`
- `app_mojo/src/main/java/git/artdeell/mojo/authenticator/impl/CommonLoginUtils.java`
- `app_mojo/src/main/java/git/artdeell/mojo/fragments/MicrosoftLoginFragment.java`

Copper-Android descends from MojoLauncher and PojavLauncher; see their histories for the authors.

Changes made by BlockComet: ported from Java/Android to Kotlin, removed Android and UI dependencies, replaced the HTTP layer with
the `Http` interface, replaced translated messages with English text, added reading the sign-in code from the redirect URL,
and returns a BlockComet `Account`.

The rest of this repository is Apache-2.0. The file above stays under LGPL-3.0: keep this notice, keep the header in the file,
and publish changes to that file under the same license.
