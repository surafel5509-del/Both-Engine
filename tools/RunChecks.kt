// Standalone entry point for the shared behaviour checks.
// Run: tools/run_checks.sh   (no Gradle, no Android SDK required)
import com.ugse.studio.CoreChecks

fun main(args: Array<String>) {
    val start = System.currentTimeMillis()
    val runner = CoreChecks.runAll()
    print(runner.report())
    val ms = System.currentTimeMillis() - start

    // Run the JUnit-facing test class too, so it is exercised on every check run.
    var junitFailures = 0
    val testClass = runCatching { Class.forName("com.ugse.studio.EngineUnitTest") }.getOrNull()
    if (testClass != null) {
        val instance = runCatching { testClass.getDeclaredConstructor().newInstance() }.getOrNull()
        if (instance == null) {
            println("FAIL  EngineUnitTest could not be instantiated")
            junitFailures++
        } else {
            for (method in testClass.declaredMethods.filter {
                it.isAnnotationPresent(org.junit.Test::class.java)
            }) {
                try {
                    method.invoke(instance)
                    println("PASS  junit/${method.name}")
                } catch (e: java.lang.reflect.InvocationTargetException) {
                    println("FAIL  junit/${method.name}")
                    println("      " + (e.targetException.message ?: e.targetException.javaClass.simpleName))
                    junitFailures++
                }
            }
        }
    }

    println("elapsed ${ms}ms")
    if (runner.failed > 0 || junitFailures > 0) {
        System.exit(1)
    }
}
