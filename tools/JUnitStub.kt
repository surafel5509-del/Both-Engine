// Minimal stand-in for the JUnit 4 annotations used by app/src/test/**.
//
// `tools/run_checks.sh` compiles the real JUnit test sources so they cannot rot
// without a JVM noticing, but it has no JUnit jar. These declarations satisfy
// the compiler and let RunChecks.kt instantiate the test class reflectively.
package org.junit

@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class Test

@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
annotation class Before

object Assert {
    @JvmStatic
    fun assertTrue(message: String, condition: Boolean) {
        if (!condition) throw AssertionError(message)
    }

    @JvmStatic
    fun assertTrue(condition: Boolean) = assertTrue("expected true", condition)

    @JvmStatic
    fun assertEquals(message: String, expected: Any?, actual: Any?) {
        if (expected != actual) throw AssertionError("$message (expected $expected, was $actual)")
    }

    @JvmStatic
    fun assertNotNull(message: String, value: Any?) {
        if (value == null) throw AssertionError(message)
    }
}
