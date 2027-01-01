import java.io.ByteArrayOutputStream
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.ngosen.android"
    compileSdk = 37
    // r28+ links 16 KB-aligned libraries, which Google Play requires for Android 15+ targets.
    ndkVersion = "30.0.16248370"

    defaultConfig {
        // Permanent once published on Google Play.
        applicationId = "io.github.ngosen.android"
        minSdk = 26
        targetSdk = 37
        // Major, minor and patch, two digits each: 1.2.3 is 10203.
        versionCode = 905
        versionName = "0.9.5"
        // Not a test suite: a timing probe of the core on a device (src/androidTest, RankTiming).
        testInstrumentationRunner = "io.github.ngosen.android.RankTiming"
    }

    // The probe types the tap bench's sentences.
    sourceSets["androidTest"].assets.srcDir(rootProject.file("tools/tap-bench"))

    signingConfigs {
        // Personal builds are signed with a key kept outside the repository, so each new
        // APK installs over the last. Without it (forks, a fresh checkout) the default debug
        // key is used. Set in ~/.gradle/gradle.properties, or as env vars.
        val store = providers.gradleProperty("ngosen.signing.storeFile")
            .orElse(providers.environmentVariable("NGOSEN_SIGNING_STORE_FILE"))
        val passwordFile = providers.gradleProperty("ngosen.signing.passwordFile")
            .orElse(providers.environmentVariable("NGOSEN_SIGNING_PASSWORD_FILE"))
        if (store.isPresent && passwordFile.isPresent) {
            create("personal") {
                val password = providers.fileContents(rootProject.layout.projectDirectory.file(passwordFile.get()))
                    .asText.get().trim()
                storeFile = file(store.get())
                storeType = "pkcs12"
                storePassword = password
                keyAlias = "angosen"
                keyPassword = password
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("personal")?.let { signingConfig = it }
        }
        release {
            // The same key as every build so far, so a release installs over a test build.
            // Unsigned without it.
            signingConfigs.findByName("personal")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    lint {
        warningsAsErrors = true
        // New AGP/SDK releases are tracked by Dependabot, not by failing every build.
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "OldTargetApi", "NewerVersionAvailable")
    }

    testOptions {
        unitTests.all { test ->
            // The tap bench runs only when tools/tap-bench/run.sh hands it a host build of the
            // core and its files; every other test run skips it.
            providers.gradlePropertiesPrefixedBy("ngosen.bench.").get().forEach { (k, v) -> test.systemProperty(k, v) }
            providers.gradleProperty("ngosen.bench.lib").orNull?.let { test.systemProperty("java.library.path", it) }
            // RadioGroupLayoutTest reads the layouts as files: an edit to them must rerun it.
            test.inputs.dir("src/main/res/layout").withPathSensitivity(PathSensitivity.RELATIVE)
        }
    }
}

dependencies {
    implementation(project(":keyboard"))
    testImplementation(libs.junit)
}

/** Builds `core-jni` with cargo and the NDK's clang for every ABI the app ships. */
abstract class CargoBuild : DefaultTask() {
    @get:Inject abstract val exec: ExecOperations

    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal abstract val crateDir: DirectoryProperty
    @get:Internal abstract val targetDir: DirectoryProperty

    /** The pinned NDK inside the SDK; it may not be installed yet. */
    @get:Input abstract val ndkPath: Property<String>
    @get:Input abstract val minSdk: Property<Int>

    /** Android ABI name to Rust target triple. */
    @get:Input abstract val abis: MapProperty<String, String>

    /** cargo to run: a rustup proxy with the Android targets, or plain `cargo` from PATH. */
    @get:Input abstract val cargo: Property<String>

    /** Where that rustup keeps its toolchains, when not in ~/.rustup. */
    @get:Input @get:Optional abstract val rustupHome: Property<String>

    @get:Input abstract val offline: Property<Boolean>

    /** A toolchain update rebuilds the library, so it and its notices come from one compiler. */
    @get:Input abstract val rustcVersion: Property<String>

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun build() {
        val ndk = File(ndkPath.get())
        val bin = ndk.resolve("toolchains/llvm/prebuilt/linux-x86_64/bin")
        if (!bin.isDirectory) {
            throw GradleException(
                "NDK not found at $ndk. Install it with: android sdk install ndk/${ndk.name}",
            )
        }
        val out = outputDir.get().asFile
        out.deleteRecursively()
        for ((abi, triple) in abis.get()) {
            // armv7's clang wrapper is named armv7a-…; the Rust triple is armv7-….
            val clangPrefix = triple.replace("armv7-", "armv7a-")
            val clang = bin.resolve("$clangPrefix${minSdk.get()}-clang").absolutePath
            val env = triple.uppercase().replace('-', '_')
            exec.exec {
                workingDir = crateDir.get().asFile
                commandLine(
                    listOf(
                        cargo.get(), "build", "--locked", "--release", "--target", triple,
                        "--target-dir", targetDir.get().asFile.absolutePath,
                    ) + if (offline.get()) listOf("--offline") else emptyList(),
                )
                if (rustupHome.isPresent) environment("RUSTUP_HOME", rustupHome.get())
                // cargo finds rustc on PATH; keep the rustc next to the chosen cargo first so a
                // system rustc without the Android targets is not picked up instead.
                File(cargo.get()).parentFile?.let { dir ->
                    environment("PATH", dir.absolutePath + File.pathSeparator + System.getenv("PATH"))
                }
                environment("CARGO_TARGET_${env}_LINKER", clang)
                environment("CARGO_TARGET_${env}_RUSTFLAGS", "-C link-arg=-Wl,-z,max-page-size=16384")
                environment("CC_${triple.replace('-', '_')}", clang)
                environment("AR_${triple.replace('-', '_')}", bin.resolve("llvm-ar").absolutePath)
            }
            val so = targetDir.get().asFile.resolve("$triple/release/libngosen_android.so")
            so.copyTo(out.resolve("$abi/libngosen_android.so"), overwrite = true)
        }
    }
}

/**
 * The compiler cargo uses: `RUSTC` when set, else rustup's rustc proxy beside the configured cargo,
 * which picks the same toolchain. `build.rustc` in a cargo config is not followed.
 */
val rustcCommand: Provider<String> = providers.environmentVariable("RUSTC")
    .orElse(providers.environmentVariable("CARGO_BUILD_RUSTC"))
    .orElse(providers.gradleProperty("ngosen.cargo").map { File(it).resolveSibling("rustc").path })
    .orElse("rustc")

val cargoBuild = tasks.register<CargoBuild>("cargoBuild") {
    val crate = rootProject.layout.projectDirectory.dir("core-jni")
    crateDir.set(crate)
    sources.from(crate.file("Cargo.toml"), crate.file("Cargo.lock"), crate.dir("src"))
    targetDir.set(layout.buildDirectory.dir("cargo"))
    ndkPath.set(androidComponents.sdkComponents.sdkDirectory.map { it.dir("ndk/${android.ndkVersion}").asFile.path })
    minSdk.set(26)
    abis.set(
        mapOf(
            "arm64-v8a" to "aarch64-linux-android",
            "armeabi-v7a" to "armv7-linux-androideabi",
            "x86_64" to "x86_64-linux-android",
        ),
    )
    outputDir.set(layout.buildDirectory.dir("rustJniLibs"))
    // Set in ~/.gradle/gradle.properties when the system cargo lacks the Android targets.
    cargo.set(providers.gradleProperty("ngosen.cargo").orElse("cargo"))
    rustupHome.set(providers.gradleProperty("ngosen.rustupHome"))
    offline.set(gradle.startParameter.isOffline)
    rustcVersion.set(
        providers.exec {
            workingDir = crate.asFile
            commandLine(rustcCommand.get(), "-vV")
            providers.gradleProperty("ngosen.rustupHome").orNull?.let { environment("RUSTUP_HOME", it) }
        }.standardOutput.asText,
    )
}

/**
 * Copies Đoán dấu's word table and names list, with their licences, from the core checkout
 * cargo fetched for the pinned commit, so the table always matches the engine that reads it
 * and its 12 MB never enter this repository. Also gathers what the "data sources and licences"
 * screen shows: the licence texts, the notice of every file the core compiles into the library,
 * those of the Rust crates linked into it, and the commits the source is at. Fails when shipped
 * data has no notice.
 *
 * What it reads is found by cargo while it runs, which Gradle cannot see as an input (a local
 * override can point the core elsewhere), so it runs on every build; it takes about a second.
 */
abstract class CoreData : DefaultTask() {
    @get:Inject abstract val exec: ExecOperations

    /** The pin: Cargo.toml names the commit, Cargo.lock records it. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val pinFiles: ConfigurableFileCollection
    @get:Input abstract val offline: Property<Boolean>
    @get:Internal abstract val crateDir: DirectoryProperty
    @get:Input abstract val cargo: Property<String>
    @get:Input @get:Optional abstract val rustupHome: Property<String>
    @get:Input abstract val files: ListProperty<String>
    /** The app's own assets, checked for a licence beside every data file. */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val ownAssets: DirectoryProperty
    @get:Input abstract val target: Property<String>
    /** The compiler cargo builds the library with, whose standard library gets linked in. */
    @get:Input abstract val rustc: Property<String>
    /** The commit this app is built from; empty when the tree differs from it or is not ours. */
    @get:Input abstract val appCommit: Property<String>
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val licence: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val notice: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun copy() {
        val json = ByteArrayOutputStream()
        exec.exec {
            workingDir = crateDir.get().asFile
            commandLine(
                listOf(cargo.get(), "metadata", "--locked", "--format-version", "1", "--filter-platform", target.get()) +
                    if (offline.get()) listOf("--offline") else emptyList(),
            )
            if (rustupHome.isPresent) environment("RUSTUP_HOME", rustupHome.get())
            standardOutput = json
        }
        @Suppress("UNCHECKED_CAST")
        val metadata = groovy.json.JsonSlurper().parseText(json.toString()) as Map<String, Any>
        @Suppress("UNCHECKED_CAST")
        val packages = metadata["packages"] as List<Map<String, Any>>
        val core = packages.single { it["name"] == "ngosen-bamboo" }
        // The crate is bamboo-rs/ in the ngosen repository; the data sits beside it.
        val crate = File(core["manifest_path"] as String).parentFile
        val data = crate.resolveSibling("data")
        outputDir.get().asFile.deleteRecursively()
        val out = outputDir.get().asFile.resolve("words")
        out.mkdirs()
        for (name in files.get()) data.resolve(name).copyTo(out.resolve(name))
        // The syllables a swipe may mean, with the notice the core keeps beside them.
        val dictionaries = data.resolve("dictionaries")
        // The list also holds ends of syllables (`ược`), for finishing a word begun; no swipe means one.
        val ends = dictionaries.resolve("vietnamese.cm.sources.tsv").readLines()
            .map { it.split('\t') }.filter { it.size > 1 && it[1].startsWith("end of ") }.map { it[0] }.toSet()
        check(ends.isNotEmpty()) { "vietnamese.cm.sources.tsv names no ends of syllables" }
        val syllables = dictionaries.resolve("vietnamese.cm.dict").readLines().filter { it !in ends }
        out.resolve("vietnamese.cm.dict").writeText(syllables.joinToString("\n", postfix = "\n"))
        out.resolve("vietnamese.cm.dict.license").writeText(ourTerms(dictionaries.resolve("LICENSE.vietnamese.cm.dict")))

        val licenses = outputDir.get().asFile.resolve("licenses")
        // The texts the notices name, as the core repository keeps them (REUSE layout).
        val texts = licenses.resolve("texts")
        crate.resolveSibling("LICENSES").copyRecursively(texts)
        // Nothing in the app is under the GPL: see NOTICE.md.
        check(texts.resolve("GPL-3.0-or-later.txt").delete()) { "the core no longer keeps the GPL text" }
        licence.get().asFile.copyTo(texts.resolve("$OURS.txt"))
        notice.get().asFile.copyTo(texts.resolve("NOTICE.txt"))
        // The core's notices name it as shipped beside them.
        texts.resolve("DATA-CREDITS.txt").writeText(ourTerms(crate.resolveSibling("DATA-CREDITS.md")).substringAfter("-->").trimStart())
        val linked = linkedPackages(metadata, packages)
        // Packages from our own repositories (the core, Tim Sen) compile data files into the
        // library; their notices reach the APK only this way. Registry crates carry their own.
        val ours = linked.filter { (it["source"] as String?).orEmpty().startsWith("git+") }
        val embedded = ours.flatMap { embeddedFiles(File(it["manifest_path"] as String).parentFile) }.distinct()
        check(embedded.isNotEmpty()) { "found no files compiled into ${ours.map { it["name"] }}" }
        // The notices are kept by file name, with the folder's before it where files share one: the
        // core has a set of lists for each BiAn layout. Two of one name would still lose one.
        val shared = embedded.groupBy { it.name }.filterValues { it.size > 1 }.keys
        val names = embedded.associateWith { if (it.name in shared) "${it.parentFile.name}-${it.name}" else it.name }
        names.entries.groupBy({ it.value }, { it.key }).values.firstOrNull { it.size > 1 }
            ?.let { throw GradleException("two compiled-in files kept as ${names[it.first()]}: $it") }
        for ((f, name) in names.entries.sortedBy { it.value }) {
            val notice = noticeOf(f) ?: throw GradleException("compiled into the library without a notice: $f")
            licenses.resolve("data/$name.license").apply { parentFile.mkdirs() }.writeText(ourTerms(notice))
        }
        licenses.resolve("crates.txt").writeText(crateNotices(linked))
        licenses.resolve("rust-std.txt").writeText(standardLibraryNotices())
        // Where the corresponding source is: this app's commit and each of our repositories at
        // the commit linked. One line each: name, repository, commit, licence; tab-separated.
        val sources = listOf(listOf("ngosen-android", APP_REPOSITORY, appCommit.get(), OURS)) +
            ours.sortedBy { it["name"] as String }.map {
                val source = (it["source"] as String).removePrefix("git+")
                listOf(
                    it["name"] as String,
                    source.substringBefore('?').substringBefore('#'),
                    source.substringAfterLast('#', ""),
                    licenceOf(it),
                )
            }
        licenses.resolve("source.txt").writeText(sources.joinToString("") { it.joinToString("\t") + "\n" })

        requireLicences(out)
        requireLicences(ownAssets.get().asFile.resolve("words"))
        requireLicences(ownAssets.get().asFile.resolve("emoji"))
    }

    /**
     * The Rust standard library is linked in too. The toolchain that builds it ships its notices
     * as HTML (`COPYRIGHT-library.html`, 1.5 MB, mostly the same few licences again and again);
     * this makes it plain text and names a repeated notice instead of repeating it.
     */
    private fun standardLibraryNotices(): String {
        val sysroot = ByteArrayOutputStream()
        exec.exec {
            workingDir = crateDir.get().asFile
            commandLine(rustc.get(), "--print", "sysroot")
            if (rustupHome.isPresent) environment("RUSTUP_HOME", rustupHome.get())
            standardOutput = sysroot
        }
        val html = File(sysroot.toString().trim(), "share/doc/rust/COPYRIGHT-library.html")
        if (!html.isFile) throw GradleException("the Rust toolchain has no $html")
        fun unescape(s: String) = s.replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
        val seen = mutableMapOf<String, String>()
        // A crate's heading, or one of its notices.
        val notice = Regex(
            """<h3>(.*?)</h3>|<summary><code>(.*?)</code></summary>\s*<pre>(.*?)</pre>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        var crate = ""
        val text = notice.replace(html.readText()) {
            if (it.groups[1] != null) {
                crate = unescape(it.groupValues[1]).removePrefix("📦").trim()
                return@replace it.value
            }
            val name = unescape(it.groupValues[2])
            val body = unescape(it.groupValues[3]).trim()
            val first = seen.putIfAbsent(body, "$crate, $name")
            // Hidden from the tag stripping below: a notice may hold text that looks like a tag.
            (if (first != null) "\n$name: as $first.\n" else "\n$name:\n\n$body\n").replace("<", "\u0001")
        }
        val body = text.replace(Regex("<title>.*?</title>", RegexOption.DOT_MATCHES_ALL), "")
        return unescape(body.replace(Regex("<[^>]+>"), "")).replace("\u0001", "<")
            .replace(Regex("[ \t]+\n"), "\n").replace(Regex("\n{3,}"), "\n\n").trim() + "\n"
    }

    /** Every data file and the notice beside it, in this folder and below. */
    private fun requireLicences(dir: File) {
        val missing = dir.walkTopDown().filter { it.isFile && !it.name.endsWith(".license") }
            .filter { f -> f.resolveSibling("${f.name}.license").let { !it.isFile || it.readText().isBlank() } }
            .toList()
        if (missing.isNotEmpty()) throw GradleException("data without a notice beside it: ${missing.map { it.name }}")
    }

    /**
     * The files `include_str!` and `include_bytes!` put into a crate's code, outside tests and
     * vendored copies; `doc = include_str!(...)` only feeds the documentation. A call whose file
     * is neither a plain string nor one [filesOfMacro] can tell fails the build rather than slip by.
     */
    private fun embeddedFiles(crate: File): List<File> {
        // Any delimiter and spacing Rust accepts: include_str!(..), include_str![..], include_str ! {..}.
        val include = Regex("""(doc\s*=\s*)?include_(?:str|bytes)\s*!\s*[(\[{]\s*(?:r#*)?(?:"([^"]+)")?""")
        return crate.walkTopDown()
            .onEnter { it.name !in setOf("tests", "target", "vendor", "examples", "benches") }
            .filter { it.isFile && it.extension == "rs" && it.name != "tests.rs" }
            .flatMap { rs ->
                // Comments blanked out, keeping offsets, so a call may span lines. A `//` counts as
                // a comment only where code can end, not inside a path such as "a//b".
                val code = rs.readText()
                    .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL)) { it.value.replace(Regex("[^\n]"), " ") }
                    .replace(Regex("""(^|(?<=[\s;,(){}\]]))//[^\n]*""", RegexOption.MULTILINE)) { " ".repeat(it.value.length) }
                include.findAll(code).filter { it.groupValues[1].isEmpty() }.flatMap {
                    val paths = it.groups[2]?.let { plain -> listOf(plain.value) }
                        ?: filesOfMacro(code, it.range.first)
                        ?: throw GradleException(
                            "cannot tell which file this compiles in: $rs:${code.take(it.range.first).count { c -> c == '\n' } + 1}",
                        )
                    paths.map { path -> rs.parentFile.resolve(path).normalize() }
                }
            }
            .toList()
    }

    /**
     * The files of `include_str!(concat!($directory, "name"))` at [at], inside a macro whose only
     * argument is that directory: one for each use of the macro. Null when the call has another
     * shape, or when a use is not a plain string or could be in another file.
     */
    private fun filesOfMacro(code: String, at: Int): List<String>? {
        val call = Regex("""include_(?:str|bytes)!\(concat!\(\$(\w+), "([^"]+)"\)\)""").matchAt(code, at) ?: return null
        val (argument, name) = call.destructured
        val macro = Regex("""macro_rules!\s*(\w+)\s*\{\s*\(\$(\w+):literal\)\s*=>""").findAll(code)
            .lastOrNull { it.range.first < at } ?: return null
        val end = code.indexOf("\n}", macro.range.first)
        // Exported, or placed before a module, a macro reaches other files.
        val reachesOut = "macro_export" in code || Regex("""\bmod\s+\w+\s*;|\buse\s+${macro.groupValues[1]}\b""") in code
        if (macro.groupValues[2] != argument || at > end || reachesOut) return null
        val uses = Regex("""\b${macro.groupValues[1]}\s*!""").findAll(code).count()
        val directories = Regex("""\b${macro.groupValues[1]}!\("([^"]*)"\)""").findAll(code).map { it.groupValues[1] }.toList()
        return directories.map { it + name }.takeIf { it.isNotEmpty() && it.size == uses }
    }

    /** A file's notice: `name.license` (REUSE) or `LICENSE.name` beside it, not empty. */
    private fun noticeOf(f: File): File? =
        listOf(f.resolveSibling("${f.name}.license"), f.resolveSibling("LICENSE.${f.name}"))
            .firstOrNull { it.isFile && it.readText().isNotBlank() }

    /**
     * The notice of data from our own repositories, with the terms it has in this app. The core
     * publishes the same lists under the GPL and the LGPL; tools/word-lists.sh does the same.
     */
    private fun ourTerms(notice: File): String {
        val text = notice.readText()
        if ("GPL" !in text) return text
        // Terms someone else gave are not ours to change; the CC BY-SA part of a notice stays as it is.
        val holders = Regex("Copyright(?:Text: (?:[0-9-]+ )?| (?:\\(c\\) )?[0-9-]+ )(?:by )?(.+)", RegexOption.IGNORE_CASE)
            .findAll(text).map { it.groupValues[1].trim() }.toSet()
        val counted = "Wikipedia, Wikiquote, Wikivoyage and Wikibooks contributors"
        check("Ngó Sen contributors" in holders && (holders - setOf("Ngó Sen contributors", counted)).isEmpty()) {
            "GPL data with other holders, $holders: $notice"
        }
        val changed = text
            .replace(Regex("GNU (Lesser )?General Public License, version [0-9.]+ or later"), "PolyForm Noncommercial License 1.0.0")
            .replace(Regex("LICENSES/L?GPL-[0-9.]+-or-later\\.txt"), "LICENSE")
            .replace(Regex("\\(L?GPL-[0-9.]+-or-later\\)"), "(PolyForm Noncommercial License 1.0.0)")
            .replace(Regex("(SPDX-License-Identifier:.*)\\bL?GPL-[0-9.]+-or-later"), "$1$OURS")
        check("GPL" !in changed && "General Public" !in changed) { "a notice still names the GPL: $notice" }
        return changed
    }

    /** The terms a package has in this app: ours for our own, its own for any other. */
    private fun licenceOf(p: Map<String, Any>): String = LICENSED_HERE[p["name"]] ?: p["license"] as String

    /**
     * The packages linked into the library: those reached from the bridge through ordinary
     * dependencies, without the procedural macros, which run only while compiling, and without
     * the bridge itself.
     */
    @Suppress("UNCHECKED_CAST")
    private fun linkedPackages(metadata: Map<String, Any>, packages: List<Map<String, Any>>): List<Map<String, Any>> {
        val resolve = metadata["resolve"] as Map<String, Any>
        val nodes = (resolve["nodes"] as List<Map<String, Any>>).associateBy { it["id"] as String }
        val byId = packages.associateBy { it["id"] as String }
        fun macro(p: Map<String, Any>) = (p["targets"] as List<Map<String, Any>>)
            .any { "proc-macro" in (it["kind"] as List<String>) }
        val root = resolve["root"] as String
        val linked = mutableSetOf<String>()
        val todo = ArrayDeque(listOf(root))
        while (todo.isNotEmpty()) {
            val id = todo.removeFirst()
            if (!linked.add(id) || macro(byId.getValue(id))) continue
            for (dep in nodes.getValue(id)["deps"] as List<Map<String, Any>>) {
                val kinds = dep["dep_kinds"] as List<Map<String, Any?>>
                if (kinds.any { it["kind"] == null }) todo.addLast(dep["pkg"] as String)
            }
        }
        return linked.map(byId::getValue).filter { it["id"] != root && !macro(it) }.sortedBy { it["name"] as String }
    }

    /** The crates' notices; a text already given for an earlier crate is named, not repeated. */
    private fun crateNotices(linked: List<Map<String, Any>>): String {
        val seen = mutableMapOf<String, String>()
        val text = StringBuilder()
        for (p in linked) {
            val name = "${p["name"]} ${p["version"]}"
            text.append("$name\nLicence: ${licenceOf(p)}\n")
            if (p["name"] in LICENSED_HERE) {
                text.append("Under these terms in this app: see NOTICE among the licences listed with these notices.\n\n\n")
                continue
            }
            val dir = File(p["manifest_path"] as String).parentFile
            val notices = dir.listFiles().orEmpty().filter {
                it.isFile && it.name.uppercase().let { n -> listOf("LICENSE", "LICENCE", "COPYING", "NOTICE").any(n::startsWith) }
            }.sortedBy { it.name }
            if (notices.isEmpty()) text.append("The licence texts are among the licences listed with these notices.\n")
            for (f in notices) {
                val body = f.readText().trim()
                val first = seen.putIfAbsent(body, "$name, ${f.name}")
                text.append(if (first != null) "\n${f.name}: as $first.\n" else "\n${f.name}:\n\n$body\n")
            }
            text.append("\n\n")
        }
        return text.toString().trimEnd() + "\n"
    }

    private companion object {
        const val APP_REPOSITORY = "https://github.com/ngosen/angosen"
        const val OURS = "PolyForm-Noncommercial-1.0.0"

        /** Our own crates, published elsewhere under other terms; what the core holds of others is named too. */
        val LICENSED_HERE = mapOf(
            "ngosen-bamboo" to "$OURS AND LGPL-2.1-or-later AND CC-BY-SA-4.0 AND ODC-By-1.0",
            "timsen" to OURS,
        )
    }
}

val coreData = tasks.register<CoreData>("coreData") {
    val crate = rootProject.layout.projectDirectory.dir("core-jni")
    crateDir.set(crate)
    licence.set(rootProject.layout.projectDirectory.file("LICENSE"))
    notice.set(rootProject.layout.projectDirectory.file("NOTICE.md"))
    pinFiles.from(crate.file("Cargo.toml"), crate.file("Cargo.lock"))
    // Gradle's --offline does not reach cargo; pass it on so cargo does not fetch either.
    offline.set(gradle.startParameter.isOffline)
    cargo.set(providers.gradleProperty("ngosen.cargo").orElse("cargo"))
    rustupHome.set(providers.gradleProperty("ngosen.rustupHome"))
    // Names only, not sayings: sayings are the Linux "old verse" option, which is not offered here.
    files.set(
        listOf("diacritics.timsen", "diacritics.timsen.license", "diacritics.names", "diacritics.names.license"),
    )
    ownAssets.set(layout.projectDirectory.dir("src/main/assets"))
    // Every ABI links the same crates; one target stands for them.
    target.set("aarch64-linux-android")
    rustc.set(rustcCommand)
    val root = rootProject.projectDir
    fun git(vararg args: String) = providers.exec {
        commandLine(listOf("git", "-C", root.path) + args)
        isIgnoreExitValue = true
    }
    val status = git("status", "--porcelain")
    // A failed status says nothing about the tree: only a successful, empty one is clean.
    val clean = status.result.map { it.exitValue == 0 }.zip(status.standardOutput.asText) { ok, out -> ok && out.isBlank() }
    // A commit names this source only if the tree is that commit and is this repository, not an
    // export inside another checkout.
    appCommit.set(
        git("rev-parse", "--show-toplevel", "HEAD").standardOutput.asText.zip(clean) { head, isClean ->
            val (top, commit) = head.lines().let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
            if (top.isNotEmpty() && File(top).canonicalFile == root.canonicalFile && isClean) commit.trim() else ""
        },
    )
    outputDir.set(layout.buildDirectory.dir("coreData"))
}

androidComponents.onVariants { variant ->
    variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoBuild, CargoBuild::outputDir)
    variant.sources.assets?.addGeneratedSourceDirectory(coreData, CoreData::outputDir)
}
