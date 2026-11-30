plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.spotless)
}

subprojects {
    apply(plugin = "com.diffplug.spotless")

    configure<com.diffplug.gradle.spotless.SpotlessExtension> {
        kotlin {
            target("**/*.kt")
            targetExclude("**/build/**")
            ktlint(libs.versions.ktlint.get()).editorConfigOverride(
                mapOf(
                    "ktlint_function_naming_ignore_when_annotated_with" to "Composable, Test",
                ),
            )
        }
        kotlinGradle {
            target("*.gradle.kts")
            targetExclude("**/build/**")
            ktlint(libs.versions.ktlint.get())
        }
    }
}

@DisableCachingByDefault(because = "Fast static source scan")
abstract class VerifyArchitectureGuardrailsTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val coreSourceDir: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val appSourceDir: DirectoryProperty

    @TaskAction
    fun verify() {
        val violations = mutableListOf<String>()
        val androidImportRegex = Regex("""^\s*import\s+android\.""")
        coreSourceDir.get().asFile.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                file.readLines().forEachIndexed { index, line ->
                    if (androidImportRegex.containsMatchIn(line)) {
                        violations +=
                            "core/${file.relativeTo(coreSourceDir.get().asFile).invariantSeparatorsPath}:" +
                            "${index + 1}: forbidden android.* import in :core -> ${line.trim()}"
                    }
                }
            }

        val rawColorRegex =
            Regex(
                """\bColor\s*\(\s*0x|\bColor\.(Black|White|Red|Green|Blue|Gray|DarkGray|LightGray|Yellow|Cyan|Magenta)\b""",
            )
        val allowedIconMask = "SolidColor(Color.White)"
        val appRoot = appSourceDir.get().asFile
        appRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val relPath = file.relativeTo(appRoot).invariantSeparatorsPath
                if (relPath == "com/garan/drytoast/ui/theme/Color.kt") return@forEach
                val isIconsFile = relPath == "com/garan/drytoast/ui/settings/DryToastIcons.kt"
                file.readLines().forEachIndexed { index, line ->
                    val sanitizedLine = if (isIconsFile) line.replace(allowedIconMask, "") else line
                    if (rawColorRegex.containsMatchIn(sanitizedLine)) {
                        violations +=
                            "app/src/main/kotlin/$relPath:${index + 1}: " +
                            "raw Color literal outside Color.kt (use MaterialTheme.colorScheme) -> ${line.trim()}"
                    }
                }
            }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Architecture guardrails failed (${violations.size} violation(s)):\n" +
                    violations.joinToString("\n") { "  - $it" },
            )
        }
    }
}

tasks.register<VerifyArchitectureGuardrailsTask>("verifyArchitectureGuardrails") {
    group = "verification"
    description = "Verifies zero android.* imports in :core and zero raw Color literals outside Color.kt in :app."
    coreSourceDir.set(layout.projectDirectory.dir("core/src/main/kotlin"))
    appSourceDir.set(layout.projectDirectory.dir("app/src/main/kotlin"))
}
