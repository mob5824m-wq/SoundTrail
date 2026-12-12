package mob5824.soundtrail.app.taste

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.MainSources

/**
 * The entry quiz's privacy claim, held to the source.
 *
 * "Answers stay on the phone" is the sort of sentence that is true on the day it is written and
 * quietly stops being true when someone adds a sync call or a debug log six months later. These
 * checks read the code that would have to change for the claim to break.
 */
class TastePrivacyTest {

    private val store = MainSources.read("taste/TasteStore.kt")
    private val quiz = MainSources.read("taste/TasteQuiz.kt")
    private val screen = MainSources.read("ui/TasteQuizScreen.kt")

    @Test fun `the quiz stores into the mood preferences file, which no backup includes`() {
        // Reusing soundtrail_mood is what makes the quiz inherit its exclusion. A different
        // file name here would put the answers outside that rule without failing anything.
        assertTrue(store.contains("const val PREFS = \"soundtrail_mood\""))
    }

    @Test fun `nothing in the quiz store reaches the network`() {
        // No HTTP, no sockets, no URLs: the store is preferences only.
        listOf("httpRequest", "HttpURLConnection", "okhttp", "URL(", "Socket", "WebView")
            .forEach { token ->
                assertFalse("TasteStore must not contain $token", store.contains(token))
            }
    }

    @Test fun `nothing in the quiz logs`() {
        // AGENTS.md rule 4: the app keeps no logs at all, so a quiz answer cannot end up in one.
        listOf("Log.", "println", "System.out", "Logcat")
            .forEach { token ->
                assertFalse("TasteStore must not contain $token", store.contains(token))
                assertFalse("TasteQuiz must not contain $token", quiz.contains(token))
                assertFalse("TasteQuizScreen must not contain $token", screen.contains(token))
            }
    }

    @Test fun `the quiz never asks for an account or a key`() {
        listOf("SecretStore", "token", "password", "apiKey", "signIn", "login")
            .forEach { token ->
                assertFalse("the quiz must not involve $token", store.contains(token))
            }
    }

    @Test fun `the quiz is not wired into cloud sync`() {
        // Taste is a local preference, not library content. If it ever becomes synced, this test
        // is the reminder that the README's privacy table has to change with it.
        //
        // Comments are stripped first: the store legitimately *mentions* backups while explaining
        // which file it shares and why, and that prose is not a sync call.
        val code = withoutComments(store)
        listOf("CloudSync", "sync", "backup", "Backup")
            .forEach { token ->
                assertFalse("the quiz store's code must not touch $token", code.contains(token))
            }
    }

    /** Drops line and block comments, so a check is about what the code does, not what it says. */
    private fun withoutComments(source: String): String = source
        .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
        .lines()
        .joinToString("\n") { line -> line.substringBefore("//") }
}
