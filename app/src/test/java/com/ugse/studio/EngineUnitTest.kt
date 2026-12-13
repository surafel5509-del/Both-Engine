package com.ugse.studio

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JUnit entry point for `./gradlew :app:testDebugUnitTest`.
 *
 * The behaviour suite itself lives in [CoreChecks] and is plain Kotlin with no
 * test framework dependency, so the exact same checks run from
 * `tools/run_checks.sh` on a machine without Gradle or the Android SDK. This
 * test only bridges the two: if any check fails, the JUnit run fails and the
 * individual failures are printed.
 */
class EngineUnitTest {

    @Test
    fun behaviourChecksAllPass() {
        val report = CoreChecks.runAll()
        val problems = report.failures.filter { it.second != null }
        if (problems.isNotEmpty()) {
            val detail = problems.joinToString("\n") { " - ${it.first}: ${it.second}" }
            assertTrue("${problems.size} engine check(s) failed:\n$detail", false)
        }
        assertTrue("no checks ran", report.passed > 0)
    }

    @Test
    fun everyShippedSampleStillLoadsAndCompiles() {
        // Samples are the user's first impression; a broken sample is a broken app.
        for (template in com.ugse.studio.editor.Templates.samples) {
            val project = com.ugse.studio.editor.Templates.createProject(
                template.name, template.kind, template.id
            )
            assertTrue("${template.id} has no scenes", project.scenes.isNotEmpty())
            assertTrue("${template.id} has no start scene", project.startSceneId != null)
            val scriptProblems = project.scripts.mapNotNull { script ->
                val program = com.ugse.studio.script.ScriptAnalyzer.compile(script.source)
                if (program.hasErrors) {
                    script.name + ": " + program.diagnostics
                        .filter { it.severity == com.ugse.studio.script.DiagnosticSeverity.Error }
                        .joinToString("; ") { it.message }
                } else null
            }
            assertTrue("${template.id} script errors: $scriptProblems", scriptProblems.isEmpty())
        }
    }
}
