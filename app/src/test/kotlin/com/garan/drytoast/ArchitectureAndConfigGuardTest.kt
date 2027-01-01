package com.garan.drytoast

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class ArchitectureAndConfigGuardTest {

    private val rootDir: File by lazy {
        val current = File(".").canonicalFile
        if (current.name == "app") current.parentFile else current
    }

    @Test
    fun composeStabilityConfig_existsAndCoversCoreDomainPackages() {
        val stabilityFile = File(rootDir, "app/compose_stability.conf")
        assertThat(stabilityFile.exists()).isTrue()

        val lines = stabilityFile.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("//") }
        assertThat(lines).containsAtLeast(
            "com.garan.drytoast.core.model.**",
            "com.garan.drytoast.core.port.**",
            "com.garan.drytoast.core.search.**",
        )
    }

    @Test
    fun productionCode_neverCallsBlockingThreadSleep() {
        val sourceDirs = listOf(
            File(rootDir, "core/src/main/kotlin"),
            File(rootDir, "data/src/main/kotlin"),
            File(rootDir, "app/src/main/kotlin"),
        )

        val violations = mutableListOf<String>()

        for (dir in sourceDirs) {
            assertThat(dir.exists()).isTrue()
            dir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    file.useLines { lines ->
                        lines.forEachIndexed { index, line ->
                            if (line.contains("Thread.sleep(")) {
                                violations.add("${file.relativeTo(rootDir)}:${index + 1} -> ${line.trim()}")
                            }
                        }
                    }
                }
        }

        assertThat(violations).isEmpty()
    }

    @Test
    fun buildGradle_defaultsToRoborazziVerifyWhenRecordPropertyNotSet() {
        val buildGradle = File(rootDir, "app/build.gradle.kts")
        assertThat(buildGradle.exists()).isTrue()
        val content = buildGradle.readText()
        assertThat(content).contains("roborazzi.test.verify")
        assertThat(content).contains("compose_stability.conf")
    }

    @Test
    fun manifest_configuresAdaptiveLauncherIconsAndStringLabel() {
        val manifestFile = File(rootDir, "app/src/main/AndroidManifest.xml")
        assertThat(manifestFile.exists()).isTrue()
        val manifest = manifestFile.readText()
        assertThat(manifest).contains("""android:icon="@mipmap/ic_launcher"""")
        assertThat(manifest).contains("""android:roundIcon="@mipmap/ic_launcher_round"""")
        assertThat(manifest).contains("""android:label="@string/app_name"""")
        assertThat(manifest).contains("""android.intent.category.LAUNCHER""")
        assertThat(manifest).contains("""android:excludeFromRecents="true"""")
        assertThat(manifest).contains("""android:resizeableActivity="true"""")
        assertThat(manifest).doesNotContain("""android:resizeableActivity="false"""")
        assertThat(manifest).doesNotContain("""android:screenOrientation=""")

        val docBuilder = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder()
        val doc = docBuilder.parse(manifestFile)
        val androidNs = "http://schemas.android.com/apk/res/android"
        val usesFeatureNodes = doc.getElementsByTagName("uses-feature")
        val optionalFeatures = mutableMapOf<String, String>()
        for (i in 0 until usesFeatureNodes.length) {
            val element = usesFeatureNodes.item(i) as org.w3c.dom.Element
            val name = element.getAttributeNS(androidNs, "name")
            val required = element.getAttributeNS(androidNs, "required")
            optionalFeatures[name] = required
        }
        assertThat(optionalFeatures).containsAtLeast(
            "android.hardware.nfc",
            "false",
            "android.hardware.camera",
            "false",
            "android.hardware.camera.any",
            "false",
            "android.hardware.location",
            "false",
            "android.hardware.location.gps",
            "false",
            "android.hardware.location.network",
            "false",
        )

        val mipmapAnyDpi = File(rootDir, "app/src/main/res/mipmap-anydpi-v26")
        assertThat(File(mipmapAnyDpi, "ic_launcher.xml").exists()).isTrue()
        assertThat(File(mipmapAnyDpi, "ic_launcher_round.xml").exists()).isTrue()

        val drawableDir = File(rootDir, "app/src/main/res/drawable")
        assertThat(File(drawableDir, "ic_launcher_background.xml").exists()).isTrue()
        assertThat(File(drawableDir, "ic_launcher_foreground.xml").exists()).isTrue()
        assertThat(File(drawableDir, "ic_launcher_monochrome.xml").exists()).isTrue()
        assertThat(File(drawableDir, "ic_dry_toast_caret.xml").exists()).isTrue()

        listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi").forEach { density ->
            val dir = File(rootDir, "app/src/main/res/mipmap-$density")
            assertThat(File(dir, "ic_launcher.png").exists()).isTrue()
            assertThat(File(dir, "ic_launcher_round.png").exists()).isTrue()
        }
    }

    @Test
    fun uiScreens_neverDefineInlineHexColorsOrAsciiIconsAndUseNavigation3() {
        val appSourceDir = File(rootDir, "app/src/main/kotlin")
        val colorViolations = mutableListOf<String>()
        val asciiIconViolations = mutableListOf<String>()

        appSourceDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val relPath = file.relativeTo(rootDir).path.replace('\\', '/')
                file.useLines { lines ->
                    lines.forEachIndexed { index, line ->
                        if (!relPath.endsWith("ui/theme/Color.kt") && line.contains("Color(0x")) {
                            colorViolations.add("$relPath:${index + 1} -> ${line.trim()}")
                        }
                        if (line.contains("\"▲\"") || line.contains("\"▼\"") || line.contains("Manage →")) {
                            asciiIconViolations.add("$relPath:${index + 1} -> ${line.trim()}")
                        }
                    }
                }
            }

        assertThat(colorViolations).isEmpty()
        assertThat(asciiIconViolations).isEmpty()

        val mainActivityContent = File(appSourceDir, "com/garan/drytoast/MainActivity.kt").readText()
        assertThat(mainActivityContent).contains("DryToastNavHost(")
        assertThat(mainActivityContent).doesNotContain("NavDisplay(")

        val navHostContent = File(appSourceDir, "com/garan/drytoast/ui/navigation/DryToastNavHost.kt").readText()
        assertThat(navHostContent).contains("NavDisplay")
        assertThat(navHostContent).contains("rememberNavBackStack")

        val onboardingFile = File(appSourceDir, "com/garan/drytoast/ui/onboarding/OnboardingScreen.kt")
        assertThat(onboardingFile.exists()).isTrue()
        val hardcodedStringViolations = mutableListOf<String>()
        var insideTestTagsObject = false
        onboardingFile.useLines { lines ->
            lines.forEachIndexed { index, line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("object OnboardingTestTags")) {
                    insideTestTagsObject = true
                } else if (insideTestTagsObject && trimmed == "}") {
                    insideTestTagsObject = false
                } else if (!insideTestTagsObject && trimmed.contains("\"")) {
                    hardcodedStringViolations.add("OnboardingScreen.kt:${index + 1} -> $trimmed")
                }
            }
        }
        assertThat(hardcodedStringViolations).isEmpty()
    }

    @Test
    fun releaseHardening_proguardRulesBaselineProfileAndMacrobenchmarkExist() {
        val proguardFile = File(rootDir, "app/proguard-rules.pro")
        assertThat(proguardFile.exists()).isTrue()
        val proguard = proguardFile.readText()
        assertThat(proguard).contains("kotlinx.serialization.Serializable")
        assertThat(proguard).contains("com.garan.drytoast.DryToastRoute")
        assertThat(proguard).contains("com.garan.drytoast.dpc.DryToastDeviceAdminReceiver")
        assertThat(proguard).contains("com.garan.drytoast.dpc.DryToastProvisioningActivity")

        val legacyDuplicateProfile = File(rootDir, "app/src/main/baseline-prof.txt")
        assertThat(legacyDuplicateProfile.exists()).isFalse()

        val baselineProfFile = File(rootDir, "app/src/main/baselineProfiles/baseline-prof.txt")
        assertThat(baselineProfFile.exists()).isTrue()
        val baselineProf = baselineProfFile.readText()
        assertThat(baselineProf).contains("com/garan/drytoast/MainActivity")
        assertThat(baselineProf).contains("com/garan/drytoast/ui/theme/ThemeKt")
        assertThat(baselineProf).contains("com/garan/drytoast/ui/navigation/DryToastNavHostKt")
        assertThat(baselineProf).contains("com/garan/drytoast/ui/home/DryToastHomeCanvasKt")
        assertThat(baselineProf).contains("com/garan/drytoast/ui/home/HomeHeadersAndBadgesKt")
        assertThat(baselineProf).contains("com/garan/drytoast/core/search/SearchEngine")
        assertThat(baselineProf).contains("com/garan/drytoast/core/cascading/CascadingResolutionEngine")
        assertThat(baselineProf).doesNotContain("DryToastThemeKt")
        assertThat(baselineProf).doesNotContain("Lcom/garan/drytoast/DryToastHomeCanvasKt;")

        val baselineGeneratorFile = File(
            rootDir,
            "benchmark/src/main/kotlin/com/garan/drytoast/benchmark/BaselineProfileGenerator.kt",
        )
        assertThat(baselineGeneratorFile.exists()).isTrue()
        val generatorContent = baselineGeneratorFile.readText()
        assertThat(generatorContent).contains("android.app.role.HOME")
        assertThat(generatorContent).contains("search_input_placeholder")
        assertThat(generatorContent).doesNotContain("search_prompt_bar")

        val startupBenchmarkFile = File(
            rootDir,
            "benchmark/src/main/kotlin/com/garan/drytoast/benchmark/StartupAndFrameTimingBenchmark.kt",
        )
        assertThat(startupBenchmarkFile.exists()).isTrue()
        val benchmarkContent = startupBenchmarkFile.readText()
        assertThat(benchmarkContent).contains("ensureDefaultHomeRoleGranted")
        assertThat(benchmarkContent).contains("SEARCH_PLACEHOLDER_TAG")
        assertThat(benchmarkContent).doesNotContain("search_prompt_bar")
    }

    @Test
    fun ciAndReleaseWorkflows_enforceSafeInputEnvReleaseSigningLintAndBenchmarkGates() {
        val releaseYml = File(rootDir, ".github/workflows/release.yml").readText()
        assertThat(releaseYml).doesNotContain("RAW_TAG=\"\${{ inputs.version }}\"")
        assertThat(releaseYml).contains("INPUT_VERSION: \${{ inputs.version }}")
        assertThat(releaseYml).doesNotContain("falling back to debug signing config")
        assertThat(releaseYml).contains("signed_with_release_key == 'true'")
        assertThat(releaseYml).contains("REQUIRE_RELEASE_SIGNING")

        val ciYml = File(rootDir, ".github/workflows/ci.yml").readText()
        assertThat(ciYml).doesNotContain(".github/workflows/ci.yml)")
        assertThat(ciYml).contains("lintRelease")
        assertThat(ciYml).contains(":benchmark:assemble")
    }

    @Test
    fun emulatorSmokeScript_failsOnEmptyOrZeroPssAndPassesOnValidPss() {
        val smokeScript = File(rootDir, "scripts/test-emulator-smoke.sh")
        assertThat(smokeScript.exists()).isTrue()

        fun runWithStubbedAdb(phoneMeminfoLine: String, tabletMeminfoLine: String): Int {
            val tempDir = kotlin.io.path.createTempDirectory("smoke-pss-guard").toFile()
            try {
                val fakeApk = File(tempDir, "app/build/outputs/apk/release/app-release.apk")
                fakeApk.parentFile?.mkdirs()
                fakeApk.writeText("stub")

                val binDir = File(tempDir, "bin").apply { mkdirs() }
                val stateFile = File(tempDir, "meminfo_calls")
                val adbStub = File(binDir, "adb")
                adbStub.writeText(
                    """
                    #!/usr/bin/env bash
                    case "$*" in
                      "devices")
                        printf "List of devices attached\nemulator-5554\tdevice\n"
                        ;;
                      "wait-for-device")
                        exit 0
                        ;;
                      *"getprop sys.boot_completed"*)
                        echo "1"
                        ;;
                      *"cmd role get-role-holders android.app.role.HOME"*)
                        echo "com.garan.drytoast"
                        ;;
                      *"dumpsys window"*)
                        echo "  mCurrentFocus=Window{123 u0 com.garan.drytoast/com.garan.drytoast.MainActivity}"
                        ;;
                      *"pidof com.garan.drytoast"*)
                        echo "4242"
                        ;;
                      *"dumpsys meminfo com.garan.drytoast"*)
                        if [ ! -f "${stateFile.absolutePath}" ]; then
                          touch "${stateFile.absolutePath}"
                          printf "%s\n" "$phoneMeminfoLine"
                        else
                          printf "%s\n" "$tabletMeminfoLine"
                        fi
                        ;;
                      *)
                        exit 0
                        ;;
                    esac
                    """.trimIndent(),
                )
                adbStub.setExecutable(true)

                val sleepStub = File(binDir, "sleep")
                sleepStub.writeText("#!/usr/bin/env bash\nexit 0\n")
                sleepStub.setExecutable(true)

                val pb = ProcessBuilder("bash", smokeScript.absolutePath)
                    .directory(tempDir)
                    .redirectErrorStream(true)
                val existingPath = pb.environment()["PATH"].orEmpty()
                pb.environment()["PATH"] = "${binDir.absolutePath}:$existingPath"
                val proc = pb.start()
                proc.inputStream.bufferedReader().readText()
                return proc.waitFor()
            } finally {
                tempDir.deleteRecursively()
            }
        }

        // Empty meminfo (missing TOTAL PSS:) must fail
        assertThat(runWithStubbedAdb("", "        TOTAL PSS:    21000       TOTAL RSS: 50000")).isNotEqualTo(0)
        // Zero PSS on Phone must fail
        assertThat(
            runWithStubbedAdb(
                "        TOTAL PSS:        0       TOTAL RSS: 50000",
                "        TOTAL PSS:    21000       TOTAL RSS: 50000",
            ),
        ).isNotEqualTo(0)
        // Empty meminfo on Tablet must fail
        assertThat(runWithStubbedAdb("        TOTAL PSS:    21000       TOTAL RSS: 50000", "")).isNotEqualTo(0)
        // Zero PSS on Tablet must fail
        assertThat(
            runWithStubbedAdb(
                "        TOTAL PSS:    21000       TOTAL RSS: 50000",
                "        TOTAL PSS:        0       TOTAL RSS: 50000",
            ),
        ).isNotEqualTo(0)
        // Valid Phone & Tablet PSS within ceiling must pass
        assertThat(
            runWithStubbedAdb(
                "        TOTAL PSS:    21450       TOTAL RSS: 50000",
                "        TOTAL PSS:    23800       TOTAL RSS: 55000",
            ),
        ).isEqualTo(0)
    }

    @Test
    fun themeAndSemanticTokens_defineMonochromeErrorRolesAndAvoidDirectColorImportsInTargetSurfaces() {
        val themeContent = File(rootDir, "app/src/main/kotlin/com/garan/drytoast/ui/theme/Theme.kt").readText()
        assertThat(themeContent).contains("error =")
        assertThat(themeContent).contains("onError =")
        assertThat(themeContent).contains("errorContainer =")
        assertThat(themeContent).contains("onErrorContainer =")

        val semanticTokenFiles = listOf(
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/DryToastMultiStateToggle.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/search/DryToastSearchSurface.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/search/SearchRows.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/home/DryToastHomeScreen.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/home/HomeLandscapeSplitLayout.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/friction/DragSortSurface.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/friction/TypedIntentionSurface.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/friction/ToasterIsometricScene.kt",
        )
        val forbiddenColorImports = listOf(
            "import com.garan.drytoast.ui.theme.AmoledBlack",
            "import com.garan.drytoast.ui.theme.PureWhite",
            "import com.garan.drytoast.ui.theme.SubtleGray",
            "import com.garan.drytoast.ui.theme.CharcoalGray",
            "import com.garan.drytoast.ui.theme.HairlineBorder",
        )
        val violations = mutableListOf<String>()
        for (relPath in semanticTokenFiles) {
            val content = File(rootDir, relPath).readText()
            for (forbidden in forbiddenColorImports) {
                if (content.contains(forbidden)) {
                    violations.add("$relPath -> $forbidden")
                }
            }
        }
        assertThat(violations).isEmpty()
    }

    @Test
    fun uiDecomposedModules_existStayUnderLineBudgetAndScopeLocationToProfiles() {
        val maxLinesBudget = 625
        val decomposedUiFiles = listOf(
            "app/src/main/kotlin/com/garan/drytoast/MainActivity.kt",
            "app/src/main/kotlin/com/garan/drytoast/DryToastRoute.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/navigation/DryToastNavHost.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/navigation/NavEntryViewModelStoreDecorator.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/SettingsRoute.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/HardenedModeScreen.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/SecurityChallengeScreens.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/ChallengeVerificationSection.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/friction/CaretTracingSurface.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/friction/ToasterIsometricScene.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/friction/ToasterLoafGeometry.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/DryToastSettingsScreen.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/SettingsDialogsAndSheets.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/SettingsComponents.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/ProfilesScreen.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/ProfilesDialogsAndSheets.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/home/DryToastHomeCanvas.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/home/HomeHeadersAndBadges.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/home/HomeLandscapeSplitLayout.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/home/HomeRatingCallout.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/ConfigureAppsScreen.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/ConfigureAppsRow.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/TriggerEditorSheet.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/DryToastTimeInputDialog.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/ProfileRulesEditorSheet.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/ProfileRuleComponents.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/ScheduleEditorFields.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/TriggerTypeEditorFields.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/NfcAutoLockEditorFields.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/ManagedAppsScreen.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/AppRestrictionEditorScreen.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/AppRestrictionEditorComponents.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/UrlRestrictionEditorCard.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/UrlListsScreen.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/settings/ConfigBackupSheets.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/navigation/AppRestrictionsNavEntries.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/navigation/SecurityAndScannerNavEntries.kt",
            "app/src/main/kotlin/com/garan/drytoast/barcode/BarcodeScannerScreen.kt",
            "app/src/main/kotlin/com/garan/drytoast/barcode/BarcodeScannerCameraPreview.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/onboarding/OnboardingScreen.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/onboarding/OnboardingCeremonialPages.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/onboarding/OnboardingQuickActionsPage.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/onboarding/OnboardingGuardDistractionsPage.kt",
            "app/src/main/kotlin/com/garan/drytoast/ui/home/HomeDefaultLauncherCallout.kt",
        )

        val budgetViolations = mutableListOf<String>()
        for (relPath in decomposedUiFiles) {
            val file = File(rootDir, relPath)
            assertThat(file.exists()).isTrue()
            val lineCount = file.useLines { it.count() }
            if (lineCount > maxLinesBudget) {
                budgetViolations += "$relPath ($lineCount lines > $maxLinesBudget budget)"
            }
        }
        assertThat(budgetViolations).isEmpty()

        // Ensure DryToastNavHost never holds a MainActivity parameter and scopes location collection to Profiles
        val navHostContent = File(rootDir, "app/src/main/kotlin/com/garan/drytoast/ui/navigation/DryToastNavHost.kt")
            .readText()
        assertThat(navHostContent).doesNotContain("import com.garan.drytoast.MainActivity")
        val navDisplayIndex = navHostContent.indexOf("NavDisplay(")
        val profilesEntryIndex = navHostContent.indexOf("entry<DryToastRoute.Profiles>")
        val locationCollectIndex = navHostContent.indexOf("locationSource.currentLocation.collectAsStateWithLifecycle")
        assertThat(navDisplayIndex).isGreaterThan(0)
        assertThat(profilesEntryIndex).isGreaterThan(navDisplayIndex)
        assertThat(locationCollectIndex).isGreaterThan(profilesEntryIndex)
    }
}
