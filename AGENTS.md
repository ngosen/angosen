# angosen — agent notes

Delta on top of the workspace `AGENTS.md`. Android keyboard (input method) for Ngó Sen.

## Commands

- Every check before a merge: `tools/check.sh` (core tests, word lists, lint, tests, build,
  native libraries). Quick build and check: `./gradlew lint test assembleDebug`
- Install on a device or emulator: `./gradlew installDebug`
- The build compiles `core-jni` (Rust) for three ABIs: it needs cargo with the
  `aarch64-linux-android`, `armv7-linux-androideabi` and `x86_64-linux-android` targets and
  the NDK pinned in `app/build.gradle.kts` (`ndkVersion`). Core tests: `cargo test --manifest-path core-jni/Cargo.toml`.
- Machine-specific settings go in `~/.gradle/gradle.properties`, never in the repository:
  `ngosen.cargo` / `ngosen.rustupHome` when the system cargo lacks the Android targets, and
  `ngosen.signing.storeFile` / `ngosen.signing.passwordFile` for the personal signing key.
- There is no CI: the organization's GitHub Actions minutes ran short. `tools/check.sh` runs
  on the machine before every merge, and Dependabot's Gradle updates are built there too.

## Boundaries

- `app/` is the Android app: the input method service (`NgoSenIme`) and the setup screen.
- The typing engine is not written here. It comes from the shared Rust core
  (`ngosen-bamboo` in `ngosen/ngosen`, pinned by commit in `core-jni/Cargo.toml`) through
  JNI; decisions that do not need Android belong in that core, testable with `cargo test`.
- `core-jni/` is the JNI bridge; `keyboard/` holds layout, touch and composing logic with no
  `android.*` imports, tested on the JVM.
- No runtime dependencies without a reason written in the PR: a keyboard runs in every
  app, so size and start-up time matter.

## Tripwires

- Never log typed text or keys. A keyboard sees passwords; logs record events, not text.
- Password fields (`TYPE_TEXT_VARIATION_PASSWORD` and friends): no learning, no suggestions of the
  keyboard's own. What an autofill service offers may show there, drawn by Android where the
  keyboard cannot read it; how many, what kind or from whom is never logged.
- The app must not request the `INTERNET` permission. Users trust a keyboard that cannot
  send anything; anything that seems to need the network needs an explicit decision first.
- `applicationId` (`io.github.ngosen.android`) is permanent once published on Google Play.
- Signing keys never enter the repository (`.gitignore` blocks `*.jks`, `*.keystore`).
- New AGP, Gradle or SDK versions arrive through Dependabot; check the AGP compatibility
  table (minimum Gradle, maximum API level) before merging one.

## Workflow

- Branch `main`; changes go through pull requests, merged once `tools/check.sh` passes on the
  branch merged with the latest `main`.
- Feature work starts from a plan the maintainer approved.
- Conventional Commits, English, no AI trailer in commit messages. PR descriptions and
  issue/PR comments end with the line `Assisted-by: AI`.
- Code comments are short and say why.
- User-facing strings are Vietnamese (`res/values/strings.xml`).
