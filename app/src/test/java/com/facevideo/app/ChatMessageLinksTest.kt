package com.facevideo.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageLinksTest {
    @Test
    fun findsHttpHttpsWwwAndBareDomainLinks() {
        val links = findChatMessageLinks(
            "HTTPS://example.com/a?q=1, www.example.org and example.de/path."
        )

        assertEquals(
            listOf(
                "HTTPS://example.com/a?q=1",
                "https://www.example.org",
                "https://example.de/path"
            ),
            links.map { it.uri }
        )
        assertEquals(
            listOf(
                "HTTPS://example.com/a?q=1",
                "www.example.org",
                "example.de/path"
            ),
            links.map { it.visibleText }
        )
    }

    @Test
    fun excludesSentencePunctuationFromClickableRange() {
        val text = "Смотри: https://example.com/page). Следующая строка."
        val link = findChatMessageLinks(text).single()

        assertEquals("https://example.com/page", link.visibleText)
        assertEquals("https://example.com/page", link.uri)
        assertEquals(text.substring(link.start, link.endExclusive), link.visibleText)
    }

    @Test
    fun turnsEmailAddressesIntoMailtoLinks() {
        val link = findChatMessageLinks("Почта: support@example.com!").single()

        assertEquals("support@example.com", link.visibleText)
        assertEquals("mailto:support@example.com", link.uri)
    }

    @Test
    fun keepsMailtoSchemeAndDoesNotLinkItsDomainSeparately() {
        val links = findChatMessageLinks("Пишите на mailto:support@example.com")
        assertEquals(1, links.size)
        assertEquals("mailto:support@example.com", links.single().uri)
    }

    @Test
    fun findsMultipleLinksInTheSameMessage() {
        val links = findChatMessageLinks(
            "Сайт https://one.example и второй www.two.example, почта help@three.example."
        )

        assertEquals(
            listOf(
                "https://one.example",
                "https://www.two.example",
                "mailto:help@three.example"
            ),
            links.map { it.uri }
        )
    }

    @Test
    fun doesNotLinkPlainTextOrDomainInsideEmailTwice() {
        val text = "Просто текст и user@example.com"
        val links = findChatMessageLinks(text)

        assertEquals(1, links.size)
        assertEquals("mailto:user@example.com", links.single().uri)
    }
}
