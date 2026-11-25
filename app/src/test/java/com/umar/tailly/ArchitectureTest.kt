package com.umar.tailly

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps the layers honest.
 *
 * The rule: screens (ui/), reminders (notify/) and widgets (widget/) never read or write the database
 * themselves. They ask a repository. That way every rule about money lives in ONE tested place,
 * instead of being rewritten, slightly differently, inside each screen.
 *
 * This test reads the source files and fails the build if one of them breaks the rule,
 * so the rule can't quietly wear away as new screens are added.
 */
class ArchitectureTest {

    /** Unit tests run from the app/ folder. */
    private val sources = File("src/main/java/com/umar/tailly")

    /** Words that only appear when code talks to the database directly. */
    private val forbidden = listOf(
        Regex("""\.database\b"""),        // app.database
        Regex("""\bAppDatabase\b"""),     // holding the database itself
        Regex("""\w+Dao\(\)"""),          // db.entryDao()
        Regex("""\bwithTransaction\b"""), // opening a transaction from a screen
    )

    @Test
    fun screensRemindersAndWidgetsNeverTouchTheDatabase() {
        assertTrue("Run from the app module: ${sources.absolutePath} not found", sources.isDirectory)

        val offenders = listOf("ui", "notify", "widget")
            .flatMap { File(sources, it).walkTopDown().filter { f -> f.extension == "kt" }.toList() }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    val code = line.substringBefore("//") // a comment may mention the words
                    if (forbidden.any { it.containsMatchIn(code) }) "${file.relativeTo(sources)}:${index + 1}  ${line.trim()}" else null
                }
            }

        assertTrue(
            "These lines talk to the database directly. Add a function to a repository in data/ and call that instead:\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    /**
     * The other direction: the data layer (tables, repositories, money rules) must not know screens exist.
     * Then the rules can be tested, and reused by a widget or a reminder, without any screen at all.
     */
    @Test
    fun theDataLayerNeverDependsOnScreens() {
        val offenders = listOf("data", "security")
            .flatMap { File(sources, it).walkTopDown().filter { f -> f.extension == "kt" }.toList() }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    if (Regex("""^import com\.umar\.tailly\.(ui|notify|widget)\.""").containsMatchIn(line)) "${file.relativeTo(sources)}:${index + 1}  ${line.trim()}" else null
                }
            }
        assertTrue("The data layer imports screen code:\n" + offenders.joinToString("\n"), offenders.isEmpty())
    }
}
