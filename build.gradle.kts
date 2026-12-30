import org.jetbrains.changelog.Changelog
import org.jetbrains.changelog.markdownToHTML
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask
import java.util.concurrent.TimeUnit

fun properties(key: String) = providers.gradleProperty(key)
fun environment(key: String) = providers.environmentVariable(key)
val localIdeaPath = providers.gradleProperty("localIdeaPath")

plugins {
    // Java support
    //id("java")
    // Kotlin support
    id("org.jetbrains.kotlin.jvm") version "2.5.0"
    // gradle-intellij-plugin - read more: https://github.com/JetBrains/gradle-intellij-plugin
    id("org.jetbrains.intellij.platform") version "2.20.1"
    // gradle-changelog-plugin - read more: https://github.com/JetBrains/gradle-changelog-plugin
    id("org.jetbrains.changelog") version "2.5.0"
}

group = properties("pluginGroup").get()
val localVersion = localVersionSuffix()
version = properties("pluginVersion").get() + localVersion

/**
 * With `localVersionLabel` set (e.g. `ORG_GRADLE_PROJECT_localVersionLabel=gerd`), local builds get a version
 * that identifies them: `<pluginVersion>-<label>.<commit count>.<commit>.m<main commit>[.dirty]`.
 * The commit count orders builds, `m<...>` is the merge base with origin/main.
 * Without the label (CI, releases) the version is just `pluginVersion`.
 * Untracked files count as changes too; ignored files do not.
 * Labelled builds cannot be signed or published.
 */
fun localVersionSuffix(): String {
    val label = properties("localVersionLabel").orNull?.takeIf { it.isNotBlank() } ?: return ""
    fun git(vararg args: String): String? = try {
        providers.exec {
            commandLine("git", *args)
            isIgnoreExitValue = true
        }.standardOutput.asText.get().trim().ifEmpty { null }
    } catch (e: Exception) {
        null
    }
    val count = git("rev-list", "--count", "HEAD") ?: return "-$label"
    val head = git("rev-parse", "--short", "HEAD")
    val main = git("merge-base", "--", "HEAD", "origin/main")?.take(7)
    // -c also reaches the status runs inside submodules, which --untracked-files does not
    // (a global status.showUntrackedFiles=no would hide untracked files of the drawio submodule)
    val dirty = git("-c", "status.showUntrackedFiles=all", "status", "--porcelain", "--untracked-files=all", "--ignore-submodules=none") != null
    return "-" + listOfNotNull(label, count, head, main?.let { "m$it" }, "dirty".takeIf { dirty }).joinToString(".")
}

// The plugin version as a resource, for the MCP serverInfo: the platform offers no public API to look it up.
val generatePluginVersion by tasks.registering {
    val version = project.version.toString()
    val outputDir = layout.buildDirectory.dir("generated/plugin-version")
    inputs.property("version", version)
    outputs.dir(outputDir)
    doLast {
        outputDir.get().file("de/docs_as_co/intellij/plugin/drawio/plugin-version.txt").asFile.apply {
            parentFile.mkdirs()
            writeText(version)
        }
    }
}
sourceSets.main { resources.srcDir(generatePluginVersion) }

// Configure project's dependencies
repositories {
    mavenCentral()

    // IntelliJ Platform Gradle Plugin Repositories Extension - read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin-repositories-extension.html
    intellijPlatform {
        defaultRepositories()

        // Needed when I download EAP versions which are only available on Maven.
        // https://github.com/JetBrains/intellij-platform-gradle-plugin/issues/1638#issuecomment-2151527333
        jetbrainsRuntime()
    }

}
dependencies {
    intellijPlatform {
        create(providers.gradleProperty("platformType"), providers.gradleProperty("platformVersion"))
        bundledPlugin("com.intellij.modules.jcef")

        // Needed when I download EAP versions which are only available on Maven.
        // https://github.com/JetBrains/intellij-platform-gradle-plugin/issues/1638#issuecomment-2151527333
        jetbrainsRuntime()
        pluginVerifier()
        testFramework(TestFrameworkType.Platform)
    }

    // NanoHTTPD for MCP HTTP server (lightweight, works well in IntelliJ plugins)
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    // Gson for JSON serialization (used by MCP server)
    implementation("com.google.code.gson:gson:2.15.0")

    // Jackson for browser communication (diagram editor)
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.23.1") {
        exclude(group = "org.jetbrains.kotlin")
    }
    implementation("com.fasterxml.jackson.core:jackson-databind:2.23.1")

    // JUnit 4 for unit testing (required by IntelliJ Platform test framework)
    testImplementation("junit:junit:4.13.2")

    // UI tests (src/testUi): IDE Starter and Driver are added by the IntelliJ Platform Gradle Plugin.
    "testUiImplementation"(platform("org.junit:junit-bom:6.1.3"))
    "testUiImplementation"("org.junit.jupiter:junit-jupiter")
    "testUiRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    // Starter brings the JUnit Vintage engine, which needs JUnit 4.
    "testUiRuntimeOnly"("junit:junit:4.13.2")
}

intellijPlatform {

    pluginConfiguration {
        description = provider {
            File(projectDir, "README.md").readText().lines().run {
                val start = "<!-- Plugin description -->"
                val end = "<!-- Plugin description end -->"

                if (!containsAll(listOf(start, end))) {
                    throw GradleException("Plugin description section not found in README.md:\n$start ... $end")
                }
                subList(indexOf(start) + 1, indexOf(end))
            }.joinToString("\n").run { markdownToHTML(this) }
        }

        changeNotes = providers.gradleProperty("pluginVersion").map { pluginVersion ->
            with(changelog) {
                renderItem(
                    (getOrNull(pluginVersion) ?: getUnreleased())
                        .withHeader(false)
                        .withEmptySections(false),
                    Changelog.OutputType.HTML,
                )
            }
        }
    }

    publishing {
        token = environment("PUBLISH_TOKEN")
        // The pluginVersion is based on the SemVer (https://semver.org) and supports pre-release labels, like 2.1.7-alpha.3
        // Specify pre-release label to publish the plugin in a custom Release Channel automatically. Read more:
        // https://plugins.jetbrains.com/docs/intellij/deployment.html#specifying-a-release-channel
        channels.set(listOf(if ("true" == environment("PRE_RELEASE").getOrElse("false")) "eap" else "default"))
    }

    pluginVerification {
        failureLevel = listOf(VerifyPluginTask.FailureLevel.INVALID_PLUGIN, VerifyPluginTask.FailureLevel.COMPATIBILITY_PROBLEMS, VerifyPluginTask.FailureLevel.NOT_DYNAMIC, VerifyPluginTask.FailureLevel.INTERNAL_API_USAGES)
        freeArgs = listOf("-mute", "TemplateWordInPluginId")
        ides {
            // recommended()
            // Configure IDE versions for verification - required on CI
            val ideVersions = properties("pluginVerifierIdeVersions").get()
            if (ideVersions.isNotBlank()) {
                create(provider { ideVersions.split(',') })
            }
            // Note: If empty, verifyPlugin task is skipped via onlyIf condition below
        }
    }

}

tasks {
    // A labelled local version must never reach the Marketplace
    listOf("signPlugin", "publishPlugin").forEach { name ->
        named(name) {
            val suffix = localVersion
            val fullVersion = version.toString()
            doFirst {
                if (suffix.isNotEmpty()) {
                    throw GradleException("Refusing to $name the local version $fullVersion: unset localVersionLabel")
                }
            }
        }
    }

    patchPluginXml {
        sinceBuild = "262.8665"
        untilBuild = provider { null }
    }
}

tasks.jar {
    doFirst{
        //check if needed draw.io submodule is initialized
        if (!File(projectDir, "src/webview/drawio/src").exists()) {
            throw GradleException("please init subprojects by execution 'git submodule update --init'")
        }
    }
    from("src/webview/drawio/src/main/webapp") {
        include("**/*")
        exclude("index.html")
        into("assets")
    }
    from("src/webview") {
        include("index.html")
        into("assets")
    }
}

kotlin {
    jvmToolchain(25)
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

tasks.test {
    // Use IntelliJ Platform test runner (JUnit 4 based)
    // Note: useJUnitPlatform() conflicts with IntelliJ Platform's test framework
}

// UI tests start a real IDE with the plugin and drive it through the Driver API.
// `testUi` builds against platformVersion and runs the tests in that IDE.
// `uiTest` repeats this for every IDE in uiTestPlatformVersions (by default the oldest supported and the newest),
// in a container (Docker or Podman) on a virtual display if one is available, otherwise directly (IDE windows open).
// Use -PuiTestContainer=false or DIAGRAMS_NET_UI_TEST_CONTAINER=false to always run them directly.
tasks.named<Test>("testUi") {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    // Starter uses the IDE's own file system classes, which extend JDK internals.
    jvmArgs("--add-exports=java.base/sun.nio.fs=ALL-UNNAMED", "--add-opens=java.base/sun.nio.fs=ALL-UNNAMED")
    // Starter and Driver come in the platform version, so the tests run in that IDE.
    systemProperty("ui.test.ide.build", properties("platformVersion").get())
    outputs.upToDateWhen { false }
}

val uiTestContainerEnabled = properties("uiTestContainer")
    .orElse(environment("DIAGRAMS_NET_UI_TEST_CONTAINER"))
    .map { it.toBoolean() }
    .getOrElse(true)
val uiTestPlatformVersions = properties("uiTestPlatformVersions").orElse(properties("platformVersion"))

/** The first container engine on the PATH that answers, or null. */
fun containerEngine(): String? = listOf("docker", "podman").firstOrNull { engine ->
    try {
        val process = ProcessBuilder(engine, "info").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        // A hanging engine (e.g. Docker Desktop still starting) must not block the build
        if (process.waitFor(10, TimeUnit.SECONDS)) {
            process.exitValue() == 0
        } else {
            process.destroyForcibly()
            false
        }
    } catch (e: java.io.IOException) {
        false
    }
}

tasks.register<Exec>("uiTestContainer") {
    group = "verification"
    description = "Runs the UI tests for every IDE in uiTestPlatformVersions in a container on a virtual display."
    notCompatibleWithConfigurationCache("Picks the container engine at execution time")
    commandLine("scripts/ui-test-container.sh")
    environment("UI_TEST_PLATFORM_VERSIONS", uiTestPlatformVersions.get())
    doFirst {
        val engine = containerEngine() ?: throw GradleException("Neither Docker nor Podman is available")
        environment("CONTAINER_ENGINE", engine)
    }
}

tasks.register<Exec>("uiTestLocal") {
    group = "verification"
    description = "Runs the UI tests for every IDE in uiTestPlatformVersions directly; IDE windows open."
    commandLine("scripts/ui-test-local.sh")
    environment("UI_TEST_PLATFORM_VERSIONS", uiTestPlatformVersions.get())
}

tasks.register("uiTest") {
    group = "verification"
    description = "Runs the UI tests for every IDE in uiTestPlatformVersions, in a container if possible."
    dependsOn(provider {
        when {
            !uiTestContainerEnabled -> "uiTestLocal"
            containerEngine() != null -> "uiTestContainer"
            else -> {
                logger.lifecycle("No container engine available, running the UI tests directly")
                "uiTestLocal"
            }
        }
    })
}

// TEMPORARY: Workaround for JCEF out-of-process bug (IJPL-184288) causing blank canvas
// Remove this once JetBrains fixes the issue
tasks.named<org.jetbrains.intellij.platform.gradle.tasks.RunIdeTask>("runIde") {
    jvmArgumentProviders += CommandLineArgumentProvider {
        listOf("-Dide.browser.jcef.out-of-process.enabled=false")
    }
}

// Task to run an external IDE installation with isolated test configuration
// Usage: ./gradlew runTestIde [-PtestIdePath=/path/to/IDE.app] [-PtestConfigName=my-config] [-PcleanConfig=true]
// Each IDE type gets its own config directory by default (e.g., test-ide-idea, test-ide-pycharm)
tasks.register<Exec>("runTestIde") {
    group = "intellij platform"
    description = "Run an external IDE with isolated test configuration and the built plugin"
    dependsOn("buildPlugin")
    val builtPluginZip = tasks.named<Zip>("buildPlugin").flatMap { it.archiveFile }

    // This task is not compatible with configuration cache because it needs
    // to evaluate properties at execution time (e.g., testIdePath from command line)
    notCompatibleWithConfigurationCache("Task properties must be evaluated at execution time")

    doFirst {
        val userHome = System.getProperty("user.home")
        val isMacOS = System.getProperty("os.name").lowercase().contains("mac")
        val isWindows = System.getProperty("os.name").lowercase().contains("windows")

        // Determine IDE path: explicit property takes precedence over auto-detection
        val customPath = properties("testIdePath").orNull
        val testIdePath: String = if (customPath != null) {
            // User specified a path - use it directly, fail if not found
            if (!File(customPath).exists()) {
                throw GradleException("IDE not found at specified path: $customPath")
            }
            customPath
        } else {
            // No path specified - search default locations based on OS
            val searchPaths: List<String> = when {
                isMacOS -> listOf(
                    "$userHome/Applications/IntelliJ IDEA.app",
                    "/Applications/IntelliJ IDEA.app"
                )
                isWindows -> listOf(
                    "$userHome\\AppData\\Local\\Programs\\IntelliJ IDEA",
                    "C:\\Program Files\\JetBrains\\IntelliJ IDEA"
                )
                else -> listOf("/opt/idea")  // Linux
            }
            val foundPath = searchPaths.firstOrNull { File(it).exists() }
            if (foundPath == null) {
                val searchedLocations = searchPaths.joinToString("\n") { "  - $it" }
                val examplePath = when {
                    isMacOS -> "$userHome/Applications/PyCharm.app"
                    isWindows -> "$userHome\\AppData\\Local\\Programs\\PyCharm"
                    else -> "/opt/pycharm"
                }
                throw GradleException("""
                    IDE not found. Searched locations:
                    $searchedLocations
                    Set -PtestIdePath=/path/to/IDE
                    Example: -PtestIdePath=$examplePath
                """.trimIndent())
            }
            foundPath
        }

        // Find IDE binary and determine env var prefix
        // Each JetBrains IDE uses its own prefix: IDEA, PYCHARM, WEBIDE, GOLAND, etc.
        data class IdeInfo(val binary: String, val envPrefix: String, val ideName: String)

        // Map of IDE binary names to (envPrefix, ideName)
        val ideMap = mapOf(
            "idea" to Pair("IDEA", "idea"),
            "pycharm" to Pair("PYCHARM", "pycharm"),
            "webstorm" to Pair("WEBIDE", "webstorm"),
            "goland" to Pair("GOLAND", "goland"),
            "clion" to Pair("CLION", "clion"),
            "rider" to Pair("RIDER", "rider"),
            "phpstorm" to Pair("PHPSTORM", "phpstorm"),
            "rubymine" to Pair("RUBYMINE", "rubymine"),
            "datagrip" to Pair("DATAGRIP", "datagrip")
        )

        val ideInfo: IdeInfo = when {
            isMacOS -> {
                val macosDir = File(testIdePath, "Contents/MacOS")
                val found = ideMap.entries.firstOrNull { File(macosDir, it.key).exists() }
                if (found != null) {
                    IdeInfo(File(macosDir, found.key).absolutePath, found.value.first, found.value.second)
                } else {
                    IdeInfo(File(macosDir, "idea").absolutePath, "IDEA", "idea")
                }
            }
            isWindows -> {
                val binDir = File(testIdePath, "bin")
                val found = ideMap.entries.firstOrNull { File(binDir, "${it.key}64.exe").exists() }
                if (found != null) {
                    IdeInfo(File(binDir, "${found.key}64.exe").absolutePath, found.value.first, found.value.second)
                } else {
                    IdeInfo(File(binDir, "idea64.exe").absolutePath, "IDEA", "idea")
                }
            }
            else -> {
                // Linux
                val binDir = File(testIdePath, "bin")
                val found = ideMap.entries.firstOrNull { File(binDir, "${it.key}.sh").exists() }
                if (found != null) {
                    IdeInfo(File(binDir, "${found.key}.sh").absolutePath, found.value.first, found.value.second)
                } else {
                    IdeInfo(File(binDir, "idea.sh").absolutePath, "IDEA", "idea")
                }
            }
        }

        // Config directory defaults to IDE-specific name (e.g., test-ide-pycharm, test-ide-webstorm)
        val testConfigName = properties("testConfigName").getOrElse("test-ide-${ideInfo.ideName}")

        // Paths - each IDE type gets its own isolated directory
        val configDir = layout.buildDirectory.dir(testConfigName).get().asFile
        val pluginsDir = File(configDir, "plugins")
        val ideaProperties = File(configDir, "idea.properties")
        val ideaVmOptions = File(configDir, "idea.vmoptions")

        // Clean config if requested
        val cleanConfig = properties("cleanConfig").getOrElse("false").toBoolean()
        if (cleanConfig && configDir.exists()) {
            println("Cleaning test config directory: $configDir")
            configDir.deleteRecursively()
        }

        // Create config directories
        listOf("config", "system", "log", "plugins").forEach {
            File(configDir, it).mkdirs()
        }

        // -PcleanPlugins=true removes ALL plugins of the test IDE (old behaviour).
        // By default only this plugin is replaced, so plugins installed into the test IDE survive.
        val cleanPlugins = properties("cleanPlugins").getOrElse("false").toBoolean()

        // system/plugins holds downloaded plugins that are installed at the next start,
        // so only clear it together with the plugins
        val pluginCache = File(configDir, "system/plugins")
        if (cleanPlugins && pluginCache.exists()) {
            println("Clearing plugin cache...")
            pluginCache.deleteRecursively()
        }
        // A pending (auto-)update of this plugin would replace the dev build at the next start
        pluginCache.walkBottomUp()
            .filter { it.name.startsWith("diagrams.net-intellij-plugin") }
            .forEach {
                println("Removing pending update: ${it.relativeTo(pluginCache)}")
                it.deleteRecursively()
            }

        // Create idea.properties with FULLY isolated paths
        // All paths are under build/<config-name>/ - NO interference with default IDE
        ideaProperties.writeText("""
            idea.config.path=${configDir.absolutePath}/config
            idea.system.path=${configDir.absolutePath}/system
            idea.log.path=${configDir.absolutePath}/log
            idea.plugins.path=${configDir.absolutePath}/plugins
            idea.scratch.path=${configDir.absolutePath}/scratches
            idea.initially.ask.config=true
        """.trimIndent() + "\n")

        // Create options directory and configure to NOT reopen last project
        val optionsDir = File(configDir, "config/options")
        optionsDir.mkdirs()
        File(optionsDir, "ide.general.xml").writeText("""
            <application>
              <component name="GeneralSettings">
                <option name="reopenLastProject" value="false" />
                <option name="showTipsOnStartup" value="false" />
                <option name="confirmExit" value="false" />
              </component>
            </application>
        """.trimIndent() + "\n")

        // Create idea.vmoptions with JCEF workaround AND path overrides
        // Using -D flags ensures these take precedence over default paths
        ideaVmOptions.writeText("""
            -Xmx4096m
            -Dide.browser.jcef.out-of-process.enabled=false
            -Didea.config.path=${configDir.absolutePath}/config
            -Didea.system.path=${configDir.absolutePath}/system
            -Didea.log.path=${configDir.absolutePath}/log
            -Didea.plugins.path=${configDir.absolutePath}/plugins
        """.trimIndent() + "\n")

        // Remove this plugin (incl. leftovers of older versions, e.g. a marketplace install),
        // or all plugins with -PcleanPlugins=true
        pluginsDir.listFiles()
            ?.filter { cleanPlugins || it.name.startsWith("diagrams.net-intellij-plugin") }
            ?.forEach {
                println("Removing plugin: ${it.name}")
                it.deleteRecursively()
            }

        // Install built plugin
        // The ZIP of this build: build/distributions keeps ZIPs of older versions, too
        val pluginZip = builtPluginZip.get().asFile

        if (pluginZip.exists()) {
            println("Installing plugin from: ${pluginZip.name}")
            copy {
                from(zipTree(pluginZip))
                into(pluginsDir)
            }
            // Verify installation
            val installedPlugin = File(pluginsDir, "diagrams.net-intellij-plugin")
            if (installedPlugin.exists()) {
                println("Plugin installed to: ${installedPlugin.absolutePath}")
            }
        } else {
            throw GradleException("Plugin ZIP $pluginZip not found - run buildPlugin first")
        }

        // Create disabled_plugins.txt to prevent loading marketplace plugin from user's config
        // This disables the plugin by ID in any OTHER location (bundled, user config, etc.)
        // Our local plugin in idea.plugins.path will still load as it's explicitly in our plugins dir
        val disabledPlugins = File(configDir, "config/disabled_plugins.txt")
        disabledPlugins.parentFile.mkdirs()
        // Note: We list plugins to disable from OTHER locations here
        // The marketplace plugin has same ID but is in a different location
        disabledPlugins.writeText("")  // Empty for now - isolation via paths should work

        // Create a launcher script that properly exports environment variables
        // This ensures they're inherited by the macOS app bundle
        // Use IDE-specific env var prefix (IDEA, PYCHARM, WEBIDE, etc.)
        // The script launches the IDE detached so Gradle can complete (allows parallel runs)
        val launcherScript = File(configDir, "launch.sh")
        val detached = properties("detached").getOrElse("true").toBoolean()
        val launchCommand = if (detached) {
            """
            # Launch detached so Gradle completes and releases lock (enables parallel IDE runs)
            nohup "${ideInfo.binary}" > /dev/null 2>&1 &
            echo "IDE launched in background (PID: ${'$'}!)"
            """.trimIndent()
        } else {
            """
            # Launch synchronously (for debugging)
            exec "${ideInfo.binary}"
            """.trimIndent()
        }
        launcherScript.writeText("""
            #!/bin/bash
            # Clear any inherited MCP port env var for clean test environment
            unset DIAGRAMS_NET_MCP_PORT_CURRENT
            export ${ideInfo.envPrefix}_PROPERTIES="${ideaProperties.absolutePath}"
            export ${ideInfo.envPrefix}_VM_OPTIONS="${ideaVmOptions.absolutePath}"
            $launchCommand
        """.trimIndent() + "\n")
        launcherScript.setExecutable(true)
        println("Using env prefix: ${ideInfo.envPrefix}_PROPERTIES, ${ideInfo.envPrefix}_VM_OPTIONS")

        println("")
        println("=== Test IDE Configuration (Fully Isolated) ===")
        println("IDE:      $testIdePath")
        println("Base dir: $configDir")
        println("  config:   ${configDir.absolutePath}/config")
        println("  system:   ${configDir.absolutePath}/system")
        println("  plugins:  ${configDir.absolutePath}/plugins")
        println("  log:      ${configDir.absolutePath}/log")
        println("JCEF workaround: -Dide.browser.jcef.out-of-process.enabled=false")
        println("Launcher:  ${launcherScript.absolutePath}")
        println("")
        println("This test IDE is FULLY ISOLATED from your default IDE installation.")
        println("================================================")

        // Set command line at execution time (after configDir is determined)
        commandLine("bash", File(configDir, "launch.sh").absolutePath)
    }
}
